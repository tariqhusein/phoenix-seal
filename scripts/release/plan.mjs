import fs from "node:fs";
import path from "node:path";
import { analyzeCommits } from "@semantic-release/commit-analyzer";
import { generateNotes } from "@semantic-release/release-notes-generator";
import {
  discoverModules,
  effectiveInternalDependencyVersions,
  ownInternalDependencyVersions,
  readPomFromDisk,
} from "./maven.mjs";
import {
  getCommitsSince,
  getHead,
  getLatestReleaseTag,
  getMainBranchTipRef,
  getRepositoryUrl,
  getTagCommit,
  isAncestor,
  isReleaseCommit,
  listMergedTags,
  mergeBase,
  readFileAtRevision,
} from "./git.mjs";
import { getOwnProjectVersion } from "./xml.mjs";
import {
  bumpVersion,
  compareVersions,
  isValidVersion,
  pickHighestVersion,
} from "./semver.mjs";

const RELEASE_RANK = { patch: 1, minor: 2, major: 3 };
const silentLogger = {
  log() {},
  error() {},
  warn() {},
  debug() {},
};

function escapeRegExp(value) {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

export function loadReleaseConfig(repoRoot) {
  const configPath = path.join(repoRoot, ".releaserc.json");
  let raw = {};
  if (fs.existsSync(configPath)) {
    raw = JSON.parse(fs.readFileSync(configPath, "utf8"));
  }
  const plugins = Array.isArray(raw.plugins) ? raw.plugins : [];
  const pluginConfig = (name) => {
    for (const entry of plugins) {
      if (entry === name) return {};
      if (Array.isArray(entry) && entry[0] === name) {
        return { ...(entry[1] || {}) };
      }
    }
    return {};
  };
  const preset = raw.preset || "conventionalcommits";
  const analyzerConfig = {
    preset,
    ...(raw.releaseRules ? { releaseRules: raw.releaseRules } : {}),
    ...(raw.commitAnalyzer || {}),
    ...pluginConfig("@semantic-release/commit-analyzer"),
  };
  if (!analyzerConfig.preset) analyzerConfig.preset = preset;
  const notesConfig = {
    preset,
    ...(raw.releaseNotesGenerator || {}),
    ...pluginConfig("@semantic-release/release-notes-generator"),
  };
  if (!notesConfig.preset) notesConfig.preset = preset;
  const githubConfig = {
    ...pluginConfig("@semantic-release/github"),
  };
  return { raw, analyzerConfig, notesConfig, githubConfig };
}

export function formatReleaseTag(commitSha, date = new Date()) {
  const year = date.getUTCFullYear();
  const month = String(date.getUTCMonth() + 1).padStart(2, "0");
  const day = String(date.getUTCDate()).padStart(2, "0");
  const shortSha = String(commitSha).trim().slice(0, 7);
  return `release-${year}-${month}-${day}-${shortSha}`;
}

export function resolveModuleBaseline(
  repoRoot,
  module,
  allTags = null,
  releaseTag = undefined,
  legacyTags = null
) {
  const latestReleaseTag =
    releaseTag === undefined ? getLatestReleaseTag(repoRoot) : releaseTag;
  if (latestReleaseTag) {
    return {
      kind: "release",
      tag: latestReleaseTag,
      version: null,
      commit: getTagCommit(repoRoot, latestReleaseTag),
    };
  }

  const tags =
    allTags ||
    listMergedTags(repoRoot, "*", getMainBranchTipRef(repoRoot));
  const moduleRegex = new RegExp(
    `^${escapeRegExp(module.id)}-v(\\d+\\.\\d+\\.\\d+(?:-[0-9A-Za-z.-]+)?)$`
  );
  const moduleTags = tags
    .filter((tag) => tag.startsWith(`${module.id}-v`))
    .map((tag) => {
      const match = moduleRegex.exec(tag);
      return match && isValidVersion(match[1]) ? { tag, version: match[1] } : null;
    })
    .filter(Boolean);
  if (moduleTags.length > 0) {
    const latestVersion = pickHighestVersion(moduleTags.map((entry) => entry.version));
    const latest = moduleTags.find((entry) => entry.version === latestVersion);
    return {
      kind: "module",
      tag: latest.tag,
      version: latest.version,
      commit: getTagCommit(repoRoot, latest.tag),
    };
  }

  // Migration fallback: before a module has its own namespaced tag, the last
  // repository-wide release tag (vX.Y.Z) is used as the historical baseline.
  const legacyRegex = /^v(\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?)$/;
  const legacyTagSource = legacyTags || listMergedTags(repoRoot);
  const legacyTagsList = legacyTagSource
    .map((tag) => {
      const match = legacyRegex.exec(tag);
      return match && isValidVersion(match[1]) ? { tag, version: match[1] } : null;
    })
    .filter(Boolean);
  if (legacyTagsList.length > 0) {
    const latestVersion = pickHighestVersion(
      legacyTagsList.map((entry) => entry.version)
    );
    const latest = legacyTagsList.find(
      (entry) => entry.version === latestVersion
    );
    return {
      kind: "legacy",
      tag: latest.tag,
      version: latest.version,
      commit: getTagCommit(repoRoot, latest.tag),
    };
  }
  return null;
}

function highestReleaseType(left, right) {
  if (!left) return right || null;
  if (!right) return left;
  return RELEASE_RANK[left] >= RELEASE_RANK[right] ? left : right;
}

function filesTouchingModule(files, modulePath) {
  const prefix = `${modulePath}/`;
  return files.filter((file) => file === modulePath || file.startsWith(prefix));
}

// GitHub squash merges land as one commit whose subject is the PR title and
// whose body lists the branch commits as bullets. When the PR title is not a
// conventional commit, those bullets are the only record of the branch's
// commit types, so each conventional bullet becomes an additional analysis
// pseudo-commit alongside the full-message original (which keeps subject and
// BREAKING CHANGE footer parsing intact).
const CONVENTIONAL_BULLET_PATTERN =
  /^\s*(?:[*+-]\s*)?((?:feat|fix|docs|style|refactor|perf|test|build|ci|chore|revert)(?:\([^)]*\))?!?:\s+\S.*)$/;

function expandCommitsForAnalysis(commits) {
  return commits.flatMap((commit) => {
    const expanded = [
      {
        hash: commit.hash,
        message: commit.message,
        relevantFiles: commit.relevantFiles,
      },
    ];
    const lines = commit.message.split(/\r?\n/);
    for (let index = 1; index < lines.length; index += 1) {
      const match = CONVENTIONAL_BULLET_PATTERN.exec(lines[index]);
      if (match) {
        expanded.push({
          hash: commit.hash,
          message: match[1],
          relevantFiles: commit.relevantFiles,
        });
      }
    }
    return expanded;
  });
}

function detectExplicitDependencyUpdates({
  repoRoot,
  baseline,
  module,
  discovery,
  fileCache,
  headPomCache,
}) {
  if (!baseline) return [];
  const baselinePom = readFileAtRevision(
    repoRoot,
    baseline.tag,
    module.pomPath,
    fileCache
  );
  if (!baselinePom) return [];
  const readBaselinePom = (filePath) =>
    readFileAtRevision(repoRoot, baseline.tag, filePath, fileCache);
  const readHeadPom = (filePath) => {
    if (!headPomCache.has(filePath)) {
      headPomCache.set(filePath, readPomFromDisk(repoRoot)(filePath));
    }
    return headPomCache.get(filePath);
  };
  const before = ownInternalDependencyVersions(
    module.path,
    baselinePom,
    readBaselinePom,
    discovery.internalGroupId,
    discovery.internalArtifactIds
  );
  const after = ownInternalDependencyVersions(
    module.path,
    module.xml,
    readHeadPom,
    discovery.internalGroupId,
    discovery.internalArtifactIds
  );
  const changes = [];
  let baselineEffective = null;

  // Compare only versions the module itself controls. If a module switches from
  // an inherited/central version to an explicit module-local version, compare
  // against the previously effective version unless that baseline was an
  // unversioned SNAPSHOT scaffold (the one-time migration baseline).
  for (const [artifactId, newEntry] of Object.entries(after)) {
    const oldEntry = before[artifactId];
    if (oldEntry) {
      if (oldEntry.version !== newEntry.version) {
        changes.push({
          artifactId,
          groupId: newEntry.groupId,
          previousVersion: oldEntry.version,
          version: newEntry.version,
        });
      }
      continue;
    }
    if (baselineEffective === null) {
      baselineEffective = effectiveInternalDependencyVersions(
        module.path,
        baselinePom,
        readBaselinePom,
        discovery.internalGroupId,
        discovery.internalArtifactIds
      );
    }
    const oldEffective = baselineEffective[artifactId];
    if (!oldEffective) continue;
    if (/-SNAPSHOT$/i.test(oldEffective.version)) continue;
    if (oldEffective.version !== newEntry.version) {
      changes.push({
        artifactId,
        groupId: newEntry.groupId,
        previousVersion: oldEffective.version,
        version: newEntry.version,
      });
    }
  }
  changes.sort((a, b) => a.artifactId.localeCompare(b.artifactId));
  return changes;
}

export async function buildReleasePlan({ repoRoot, config } = {}) {
  if (!repoRoot) throw new Error("repoRoot is required");
  const releaseConfig = config || loadReleaseConfig(repoRoot);
  const discovery = discoverModules(repoRoot);
  const mainBranchTags = listMergedTags(
    repoRoot,
    "*",
    getMainBranchTipRef(repoRoot)
  );
  const legacyMergedTags = listMergedTags(repoRoot);
  const releaseTag = getLatestReleaseTag(repoRoot);
  const headSha = getHead(repoRoot);
  const releaseTagPreview = formatReleaseTag(headSha);
  const gitCache = { ranges: new Map(), commits: new Map() };
  const fileCache = new Map();
  const headPomCache = new Map();
  const ancestryCache = new Map();
  const mergeBaseCache = new Map();
  const planModules = [];

  const isAncestorOfHead = (commit) => {
    if (!ancestryCache.has(commit)) {
      ancestryCache.set(commit, isAncestor(repoRoot, commit, headSha));
    }
    return ancestryCache.get(commit);
  };
  const mergeBaseWithHead = (commit) => {
    if (!mergeBaseCache.has(commit)) {
      mergeBaseCache.set(commit, mergeBase(repoRoot, headSha, commit));
    }
    return mergeBaseCache.get(commit);
  };

  for (const module of discovery.modules) {
    const baseline = resolveModuleBaseline(
      repoRoot,
      module,
      mainBranchTags,
      releaseTag,
      legacyMergedTags
    );
    let baselineIsAncestor = true;
    if (baseline) {
      baselineIsAncestor = isAncestorOfHead(baseline.commit);
      if (baseline.kind === "module" || baseline.kind === "release") {
        const comparisonRevision =
          baseline.kind === "release" && !baselineIsAncestor
            ? mergeBaseWithHead(baseline.commit)
            : baseline.commit;
        const baselinePomXml = comparisonRevision
          ? readFileAtRevision(
              repoRoot,
              comparisonRevision,
              module.pomPath,
              fileCache
            )
          : null;
        const baselineVersion = baselinePomXml
          ? getOwnProjectVersion(baselinePomXml, module.pomPath)
          : baseline.kind === "module"
            ? baseline.version
            : null;
        if (
          baselineVersion !== null &&
          compareVersions(module.pom.version, baselineVersion) !== 0
        ) {
          throw new Error(
            baseline.kind === "module"
              ? `Module ${module.id} POM version ${module.pom.version} does not match latest release tag ${baseline.tag}`
              : `Module ${module.id} POM version ${module.pom.version} does not match release baseline tag ${baseline.tag} (expected ${baselineVersion})`
          );
        }
      }
    }

    const allCommits = getCommitsSince(
      repoRoot,
      baseline?.tag || null,
      gitCache
    );
    const commits = allCommits
      .filter((commit) => !isReleaseCommit(commit))
      .map((commit) => ({
        ...commit,
        relevantFiles: filesTouchingModule(commit.files, module.path),
      }))
      .filter((commit) => commit.relevantFiles.length > 0);

    const analysisCommits = expandCommitsForAnalysis(commits);
    let semanticReleaseType = null;
    if (commits.length > 0) {
      semanticReleaseType = await analyzeCommits(releaseConfig.analyzerConfig, {
        commits: analysisCommits.map((commit) => ({
          hash: commit.hash,
          message: commit.message,
        })),
        cwd: repoRoot,
        logger: silentLogger,
      });
    }

    const dependencyChanges = baselineIsAncestor
      ? detectExplicitDependencyUpdates({
          repoRoot,
          baseline,
          module,
          discovery,
          fileCache,
          headPomCache,
        })
      : [];
    const releaseType = highestReleaseType(
      semanticReleaseType,
      dependencyChanges.length > 0 ? "patch" : null
    );

    let reason;
    if (semanticReleaseType && dependencyChanges.length > 0) {
      const updates = dependencyChanges
        .map(
          (change) =>
            `${change.artifactId} ${change.previousVersion} -> ${change.version}`
        )
        .join(", ");
      reason = `conventional commit (${semanticReleaseType}) and explicit internal dependency update (${updates})`;
    } else if (semanticReleaseType) {
      reason = `conventional commit (${semanticReleaseType})`;
    } else if (dependencyChanges.length > 0) {
      reason = `internal dependency explicitly updated (${dependencyChanges
        .map(
          (change) =>
            `${change.artifactId} ${change.previousVersion} -> ${change.version}`
        )
        .join(", ")})`;
    } else {
      reason = "No relevant changes";
    }

    const nextVersion = releaseType
      ? bumpVersion(module.pom.version, releaseType)
      : null;

    planModules.push({
      ...module,
      module,
      baseline,
      commits: analysisCommits.map((commit) => ({
        hash: commit.hash,
        message: commit.message.split(/\r?\n/, 1)[0],
        relevantFiles: commit.relevantFiles,
      })),
      semanticReleaseType,
      dependencyChanges,
      releaseType,
      currentVersion: module.pom.version,
      nextVersion,
      reason,
      action: releaseType ? "RELEASE" : "SKIP",
    });
  }

  return {
    repoRoot,
    config: releaseConfig,
    releaseTag: releaseTagPreview,
    root: {
      ...discovery.root,
      action: "NOT RELEASED",
      currentVersion: discovery.root.version,
      nextVersion: null,
      reason:
        "Root parent POM is fixed build infrastructure and has no independent release stream",
    },
    modules: planModules,
    releases: planModules.filter((entry) => entry.action === "RELEASE"),
  };
}

export function formatReleasePlan(plan) {
  const lines = ["Independent release analysis", ""];
  lines.push(
    `Release tag preview: ${plan.releaseTag} (derived from current HEAD; the final tag is computed after release commits exist)`
  );
  lines.push("");
  for (const entry of plan.modules) {
    lines.push(entry.id);
    lines.push(`  Current version: ${entry.currentVersion}`);
    lines.push(`  Next version:    ${entry.nextVersion || "-"}`);
    lines.push(`  Reason:          ${entry.reason}`);
    lines.push(`  Action:          ${entry.action}`);
    lines.push("");
  }
  lines.push(`root-parent (${plan.root.artifactId})`);
  lines.push(`  Current version: ${plan.root.currentVersion} (fixed build descriptor)`);
  lines.push(`  Next version:    -`);
  lines.push(`  Reason:          ${plan.root.reason}`);
  lines.push(`  Action:          ${plan.root.action}`);
  return lines.join("\n");
}

function safeRepositoryUrl(repoRoot) {
  const fallback = "https://github.com/tariqhusein/phoenix-seal.git";
  try {
    const candidate = getRepositoryUrl(repoRoot);
    const parsed = new URL(candidate);
    if (["http:", "https:", "ssh:"].includes(parsed.protocol)) {
      return candidate;
    }
  } catch {
    // Fall through to the canonical repository URL for local/file remotes.
  }
  return fallback;
}

export async function generateModuleReleaseNotes({
  repoRoot,
  entry,
  config,
  gitHead,
  releaseTag,
}) {
  const releaseConfig = config || loadReleaseConfig(repoRoot);
  const repositoryUrl = safeRepositoryUrl(repoRoot);
  const lastRelease = entry.baseline
    ? { gitTag: entry.baseline.tag, gitHead: entry.baseline.commit }
    : { gitTag: null, gitHead: null };
  const notes = await generateNotes(releaseConfig.notesConfig, {
    commits: entry.commits.map((commit) => ({
      hash: commit.hash,
      message: commit.message,
    })),
    lastRelease,
    nextRelease: {
      version: entry.nextVersion,
      gitTag: releaseTag,
      gitHead: gitHead || "HEAD",
      name: `${entry.artifactId} v${entry.nextVersion}`,
    },
    options: { repositoryUrl },
    cwd: repoRoot,
    logger: silentLogger,
  });
  return notes || `Release ${entry.artifactId} ${entry.nextVersion}`;
}
