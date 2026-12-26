import { spawnSync } from "node:child_process";

export function runGit(repoRoot, args, { allowFailure = false, env = process.env } = {}) {
  const result = spawnSync("git", args, {
    cwd: repoRoot,
    encoding: "utf8",
    env,
    maxBuffer: 32 * 1024 * 1024,
  });
  if (result.error) {
    throw result.error;
  }
  if (result.status !== 0 && !allowFailure) {
    throw new Error(
      `git ${args.join(" ")} failed (exit ${result.status}): ${(result.stderr || "").trim()}`
    );
  }
  return {
    status: result.status,
    stdout: (result.stdout || "").trim(),
    stderr: (result.stderr || "").trim(),
  };
}

export function getHead(repoRoot) {
  return runGit(repoRoot, ["rev-parse", "HEAD"]).stdout;
}

export function getStatusPorcelain(repoRoot) {
  return runGit(repoRoot, ["status", "--porcelain"]).stdout;
}

export function getMergeBaseHead(repoRoot) {
  return runGit(repoRoot, ["rev-parse", "HEAD"]).stdout;
}

export function listMergedTags(repoRoot, pattern = "*", ref = "HEAD") {
  const { stdout } = runGit(repoRoot, [
    "tag",
    "--merged",
    ref,
    "--list",
    pattern,
  ]);
  return stdout ? stdout.split(/\r?\n/).filter(Boolean) : [];
}

export function getTagCommit(repoRoot, tag) {
  return runGit(repoRoot, ["rev-list", "-n", "1", tag]).stdout;
}

export function isAncestor(repoRoot, ancestor, descendant) {
  const result = runGit(
    repoRoot,
    ["merge-base", "--is-ancestor", ancestor, descendant],
    { allowFailure: true }
  );
  if (result.status === 0) return true;
  if (result.status === 1) return false;
  throw new Error(
    `git merge-base --is-ancestor ${ancestor} ${descendant} failed (exit ${result.status}): ${result.stderr}`
  );
}

export function mergeBase(repoRoot, left, right) {
  return runGit(repoRoot, ["merge-base", left, right]).stdout;
}

export function getMainBranchTipRef(repoRoot) {
  for (const ref of ["refs/remotes/origin/main", "refs/heads/main"]) {
    const result = runGit(repoRoot, ["rev-parse", "--verify", "--quiet", ref], {
      allowFailure: true,
    });
    if (result.status === 0) return ref;
  }
  return "HEAD";
}

/**
 * Latest `release-*` tag reachable from the main branch tip. Origin's main
 * ref is preferred so a workflow re-run for an older push SHA still sees the
 * release tag pushed to main by a later run.
 */
export function getLatestReleaseTag(repoRoot) {
  const ref = getMainBranchTipRef(repoRoot);
  const result = runGit(
    repoRoot,
    ["describe", "--tags", "--abbrev=0", "--match", "release-*", ref],
    { allowFailure: true }
  );
  if (result.status !== 0) return null;
  const tag = result.stdout.trim();
  return tag || null;
}

export function tagExists(repoRoot, tag) {
  const result = runGit(repoRoot, ["rev-parse", "--verify", "--quiet", `refs/tags/${tag}`], {
    allowFailure: true,
  });
  return result.status === 0;
}

export function readFileAtRevision(repoRoot, revision, filePath, cache) {
  const key = `${revision}:${filePath}`;
  if (cache?.has(key)) return cache.get(key);
  const result = runGit(repoRoot, ["show", `${revision}:${filePath}`], {
    allowFailure: true,
  });
  const content = result.status === 0 ? result.stdout : null;
  cache?.set(key, content);
  return content;
}

export function isReleaseCommit(commit) {
  const subject = (commit.message || "").split(/\r?\n/, 1)[0].trim();
  return /^chore\(release\):/i.test(subject);
}

/**
 * Return non-merge commits reachable from HEAD and not from baselineTag.
 * The range is newest-first, matching semantic-release's commit order.
 */
export function getCommitsSince(repoRoot, baselineTag, cache) {
  const cacheKey = baselineTag || "<root>";
  if (cache?.ranges?.has(cacheKey)) return cache.ranges.get(cacheKey);
  const range = baselineTag ? `${baselineTag}..HEAD` : "HEAD";
  const { stdout } = runGit(repoRoot, ["rev-list", "--no-merges", range]);
  const hashes = stdout ? stdout.split(/\r?\n/).filter(Boolean) : [];
  const commits = [];
  for (const hash of hashes) {
    if (cache?.commits?.has(hash)) {
      commits.push(cache.commits.get(hash));
      continue;
    }
    const show = runGit(repoRoot, [
      "show",
      "-s",
      "--format=%H%x00%P%x00%B",
      hash,
    ]).stdout;
    const [fullHash, parentsRaw, ...messageParts] = show.split("\0");
    const message = messageParts.join("\0").replace(/\s+$/, "");
    const filesResult = runGit(repoRoot, [
      "diff-tree",
      "--no-commit-id",
      "--name-only",
      "-r",
      "--root",
      hash,
    ]);
    const files = filesResult.stdout
      ? filesResult.stdout.split(/\r?\n/).filter(Boolean)
      : [];
    const commit = {
      hash: fullHash || hash,
      parents: parentsRaw ? parentsRaw.split(/\s+/).filter(Boolean) : [],
      message,
      files,
    };
    cache?.commits?.set(hash, commit);
    commits.push(commit);
  }
  cache?.ranges?.set(cacheKey, commits);
  return commits;
}

export function getRepositoryUrl(repoRoot) {
  const { stdout } = runGit(repoRoot, ["remote", "get-url", "origin"]);
  return normalizeRepositoryUrl(stdout);
}

export function normalizeRepositoryUrl(url) {
  let normalized = url.trim();
  const scp = /^(?:[^@]+@)?([^:]+):(.+)$/.exec(normalized);
  if (scp && !normalized.includes("://") && !/^[A-Za-z]:[\\/]/.test(normalized)) {
    normalized = `https://${scp[1]}/${scp[2]}`;
  }
  normalized = normalized.replace(/^https?:\/\/[^@/]+@/, "https://");
  return normalized;
}

export function commitFile(repoRoot, filePath, message) {
  runGit(repoRoot, ["add", "--", filePath]);
  runGit(repoRoot, ["commit", "-m", message]);
  return getHead(repoRoot);
}

export function createAnnotatedTag(repoRoot, tag, message) {
  runGit(repoRoot, ["tag", "-a", tag, "-m", message]);
}

export function deleteTag(repoRoot, tag) {
  runGit(repoRoot, ["tag", "-d", tag], { allowFailure: true });
}

export function pushHeadAndTag(repoRoot, branch, tag) {
  runGit(repoRoot, [
    "push",
    "--atomic",
    "origin",
    `HEAD:${branch}`,
    `refs/tags/${tag}`,
  ]);
}
