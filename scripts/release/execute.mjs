import fs from "node:fs";
import path from "node:path";
import {
  commitFile,
  createAnnotatedTag,
  deleteTag,
  getHead,
  getRepositoryUrl,
  getStatusPorcelain,
  pushHeadAndTag,
  runGit,
  tagExists,
} from "./git.mjs";
import { generateModuleReleaseNotes } from "./plan.mjs";
import {
  getOwnProjectVersion,
  setProjectVersion,
  updateDependencyVersions,
} from "./xml.mjs";

function modulePomAbsolutePath(repoRoot, entry) {
  return path.join(repoRoot, ...entry.pomPath.split("/"));
}

export async function executeReleasePlan({
  repoRoot,
  plan,
  publisher,
  env = process.env,
  logger = console,
}) {
  if (!publisher) throw new Error("A publisher is required for release execution");
  if (plan.releases.length === 0) {
    logger.log("No independent releases required.");
    return { released: [] };
  }

  const status = getStatusPorcelain(repoRoot);
  if (status) {
    throw new Error(
      `Refusing to execute releases with a dirty working tree:\n${status}`
    );
  }

  const repositoryUrl = getRepositoryUrl(repoRoot);
  await publisher.deployParentDescriptor({
    repoRoot,
    root: plan.root,
    env,
  });

  // Map each discovered module's id to its target version so that when each
  // module is built and published, its internal dependencies on sibling
  // modules reference the versions of those siblings (released in this
  // batch or already released).
  const depVersionUpdates = new Map();
  for (const entry of plan.modules || []) {
    if (!entry.id) continue;
    depVersionUpdates.set(entry.id, entry.nextVersion || entry.currentVersion);
  }

  const released = [];
  for (const entry of plan.releases) {
    const pomAbsolutePath = modulePomAbsolutePath(repoRoot, entry);
    const originalXml = fs.readFileSync(pomAbsolutePath, "utf8");
    const observedVersion = getOwnProjectVersion(originalXml, entry.pomPath);
    if (observedVersion !== entry.currentVersion) {
      throw new Error(
        `Stale release plan for ${entry.id}: expected ${entry.currentVersion}, found ${observedVersion}`
      );
    }
    if (tagExists(repoRoot, entry.nextTag)) {
      logger.log(`Release tag already exists for ${entry.id}: ${entry.nextTag}; skipping module.`);
      // Restore the original POM in case it was partially updated, then skip.
      fs.writeFileSync(pomAbsolutePath, originalXml, "utf8");
      continue;
    }

    const notes = await generateModuleReleaseNotes({
      repoRoot,
      entry,
      config: plan.config,
      gitHead: getHead(repoRoot),
    });
    let nextXml = setProjectVersion(
      originalXml,
      entry.nextVersion,
      entry.pomPath
    );
    nextXml = updateDependencyVersions(nextXml, depVersionUpdates);
    fs.writeFileSync(pomAbsolutePath, nextXml, "utf8");

    try {
      await publisher.deployModule(entry, entry.nextVersion, { repoRoot, env });
    } catch (error) {
      // Publishing failed: do not create a release commit, tag, or GitHub Release.
      fs.writeFileSync(pomAbsolutePath, originalXml, "utf8");
      throw new Error(
        `Publishing failed for ${entry.id} ${entry.nextVersion}; POM restored and module was not marked released: ${error.message}`
      );
    }

    let commitHash;
    try {
      commitHash = commitFile(
        repoRoot,
        entry.pomPath,
        `chore(release): ${entry.artifactId} ${entry.nextVersion} [skip ci]`
      );
    } catch (error) {
      // The artifact may already be published, but do not leave a half-made
      // release: restore the POM and unstage it so the module is not marked.
      fs.writeFileSync(pomAbsolutePath, originalXml, "utf8");
      runGit(repoRoot, ["reset", "--", entry.pomPath], { allowFailure: true });
      throw new Error(
        `Artifact ${entry.id} ${entry.nextVersion} was published but the release commit failed; POM restored and module was not tagged: ${error.message}`
      );
    }
    try {
      createAnnotatedTag(
        repoRoot,
        entry.nextTag,
        `Release ${entry.artifactId} ${entry.nextVersion}`
      );
      pushHeadAndTag(repoRoot, "main", entry.nextTag);
    } catch (error) {
      deleteTag(repoRoot, entry.nextTag);
      runGit(repoRoot, ["reset", "--hard", "HEAD~1"], { allowFailure: true });
      throw new Error(
        `Failed to push release commit/tag for ${entry.id} ${entry.nextVersion}; remote refs were not updated. The Maven artifact may already have been published and needs reconciliation: ${error.message}`
      );
    }

    const release = await publisher.ensureRelease({
      entry,
      version: entry.nextVersion,
      notes,
      repoRoot,
      env,
      repositoryUrl,
    });
    released.push({
      id: entry.id,
      version: entry.nextVersion,
      tag: entry.nextTag,
      commit: commitHash,
      release,
    });
    logger.log(`Released ${entry.id} ${entry.nextVersion} (${entry.nextTag})`);
  }

  return { released };
}
