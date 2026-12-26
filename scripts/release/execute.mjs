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
import { formatReleaseTag, generateModuleReleaseNotes } from "./plan.mjs";
import {
  getOwnProjectVersion,
  setProjectVersion,
  updateDependencyVersions,
} from "./xml.mjs";

function modulePomAbsolutePath(repoRoot, entry) {
  return path.join(repoRoot, ...entry.pomPath.split("/"));
}

async function buildCombinedReleaseNotes({
  repoRoot,
  plan,
  releasedEntries,
  finalHead,
  finalTag,
}) {
  const sections = [];
  for (const item of releasedEntries) {
    const notes = await generateModuleReleaseNotes({
      repoRoot,
      entry: item.entry,
      config: plan.config,
      gitHead: finalHead,
      releaseTag: finalTag,
    });
    sections.push(
      `## ${item.entry.artifactId} v${item.entry.nextVersion}\n\n${notes.trim()}`
    );
  }
  return `# PhoenixSeal ${finalTag}\n\n${sections.join("\n\n")}`;
}

export async function executeReleasePlan({
  repoRoot,
  plan,
  publisher,
  env = process.env,
  logger = console,
  now = new Date(),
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

  const startingHead = getHead(repoRoot);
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

  const releasedEntries = [];
  let runTag = null;
  let tagCreated = false;
  let pushed = false;

  const rollbackLocal = () => {
    if (tagCreated && runTag) {
      deleteTag(repoRoot, runTag);
    }
    runGit(repoRoot, ["reset", "--hard", startingHead], { allowFailure: true });
  };

  try {
    for (const entry of plan.releases) {
      const pomAbsolutePath = modulePomAbsolutePath(repoRoot, entry);
      const originalXml = fs.readFileSync(pomAbsolutePath, "utf8");
      const observedVersion = getOwnProjectVersion(originalXml, entry.pomPath);
      if (observedVersion !== entry.currentVersion) {
        throw new Error(
          `Stale release plan for ${entry.id}: expected ${entry.currentVersion}, found ${observedVersion}`
        );
      }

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
        fs.writeFileSync(pomAbsolutePath, originalXml, "utf8");
        runGit(repoRoot, ["reset", "--", entry.pomPath], { allowFailure: true });
        throw new Error(
          `Artifact ${entry.id} ${entry.nextVersion} was published but the release commit failed; POM restored and module was not tagged: ${error.message}`
        );
      }
      releasedEntries.push({ entry, commitHash });
    }

    const finalHead = getHead(repoRoot);
    runTag = formatReleaseTag(finalHead, now);
    if (tagExists(repoRoot, runTag)) {
      // Defense-in-depth: the tag embeds the final commit SHA, so an existing
      // tag for this commit should already have been resolved as the baseline
      // and produced zero releases. Never touch a pre-existing tag.
      throw new Error(
        `Release tag ${runTag} already exists for ${finalHead}; refusing to overwrite`
      );
    }
    createAnnotatedTag(repoRoot, runTag, `Release ${runTag}`);
    tagCreated = true;
    try {
      pushHeadAndTag(repoRoot, "main", runTag);
    } catch (error) {
      throw new Error(
        `Failed to push release commit/tag ${runTag} to main; remote refs were not updated. The Maven artifacts may already have been published and need reconciliation: ${error.message}`
      );
    }
    pushed = true;
  } catch (error) {
    if (!pushed) {
      rollbackLocal();
    }
    throw error;
  }

  let combinedNotes;
  let release;
  try {
    combinedNotes = await buildCombinedReleaseNotes({
      repoRoot,
      plan,
      releasedEntries,
      finalHead: getHead(repoRoot),
      finalTag: runTag,
    });
    release = await publisher.ensureRelease({
      tag: runTag,
      version: runTag,
      name: `Release ${runTag}`,
      notes: combinedNotes,
      modules: releasedEntries.map((item) => ({
        id: item.entry.id,
        artifactId: item.entry.artifactId,
        version: item.entry.nextVersion,
      })),
      repoRoot,
      env,
      repositoryUrl,
    });
  } catch (error) {
    // The release commit and tag are already on the remote; keep local state
    // aligned with what was pushed instead of rewinding.
    throw error;
  }

  const released = releasedEntries.map((item) => ({
    id: item.entry.id,
    version: item.entry.nextVersion,
    tag: runTag,
    commit: item.commitHash,
    release,
  }));
  logger.log(
    `Released ${released.length} module(s) under ${runTag}: ${released
      .map((entry) => `${entry.id}@${entry.version}`)
      .join(", ")}`
  );
  return { released, tag: runTag, release, notes: combinedNotes };
}
