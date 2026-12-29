import { spawnSync } from "node:child_process";
import * as semanticReleaseGithub from "@semantic-release/github";

function runMaven(repoRoot, args, env) {
  const isWindows = process.platform === "win32";
  const command = isWindows ? "mvnw.cmd" : "./mvnw";
  const result = spawnSync(command, args, {
    cwd: repoRoot,
    env: { ...process.env, ...env },
    stdio: "inherit",
    shell: isWindows,
  });
  if (result.error) throw result.error;
  if (result.status !== 0) {
    throw new Error(`Maven command failed (${result.status}): ${command} ${args.join(" ")}`);
  }
}

function packageCoordinates(groupId, artifactId, version) {
  return {
    directory: groupId.split(".").join("/"),
    artifact: artifactId,
    version,
  };
}

function githubRepoParts(env) {
  if (env.GITHUB_REPOSITORY && env.GITHUB_REPOSITORY.includes("/")) {
    const [owner, repo] = env.GITHUB_REPOSITORY.split("/", 2);
    return { owner, repo };
  }
  return { owner: "tariqhusein", repo: "phoenix-seal" };
}

async function artifactExistsOnGitHubPackages({ root, env }) {
  const token = env.MAVEN_PASSWORD || env.GITHUB_TOKEN || env.GH_TOKEN;
  if (!token) return false;
  const { owner, repo } = githubRepoParts(env);
  const coordinates = packageCoordinates(root.groupId, root.artifactId, root.version);
  const url = `https://maven.pkg.github.com/${owner}/${repo}/${coordinates.directory}/${coordinates.artifact}/${coordinates.version}/${coordinates.artifact}-${coordinates.version}.pom`;
  const username =
    env.MAVEN_USERNAME || env.GITHUB_ACTOR || "github-actions[bot]";
  const authorization = Buffer.from(`${username}:${token}`).toString("base64");
  const response = await fetch(url, {
    method: "GET",
    headers: {
      Authorization: `Basic ${authorization}`,
      Accept: "application/xml",
    },
  });
  if (response.ok) return true;
  if (response.status === 404) return false;
  const body = await response.text().catch(() => "");
  throw new Error(
    `Unable to verify whether root build descriptor ${root.groupId}:${root.artifactId}:${root.version} exists (${response.status}): ${body}`
  );
}

async function findExistingRelease({ tag, env }) {
  const token = env.GH_TOKEN || env.GITHUB_TOKEN;
  if (!token) return null;
  const { owner, repo } = githubRepoParts(env);
  const apiBase = env.GITHUB_API_URL || "https://api.github.com";
  try {
    const response = await fetch(
      `${apiBase}/repos/${owner}/${repo}/releases/tags/${encodeURIComponent(tag)}`,
      {
        headers: {
          Authorization: `Bearer ${token}`,
          Accept: "application/vnd.github+json",
          "X-GitHub-Api-Version": "2022-11-28",
        },
      }
    );
    if (response.status === 404) return null;
    if (!response.ok) {
      const body = await response.text();
      throw new Error(
        `GitHub API failed checking release for ${tag} (${response.status}): ${body}`
      );
    }
    return await response.json();
  } catch (error) {
    // Transient network or TLS failures must not abort a production release
    // run mid-flight: treat the check as "no existing release" and let the
    // publisher decide. Releasing when the run tag already exists is guarded
    // separately by the tag-ownership check in execute.mjs.
    console.warn(
      `Could not check whether a GitHub Release already exists for ${tag} (${error.message}); assuming none and proceeding.`
    );
    return null;
  }
}

export function parentDeployArgs() {
  return [
    "-B",
    "-ntp",
    "-N",
    "-f",
    "pom.xml",
    "-Pgithub-packages",
    "deploy",
    "-DskipTests",
    "-DperformRelease=true",
  ];
}

export function moduleDeployArgs(entry) {
  return [
    "-B",
    "-ntp",
    "-f",
    entry.pomPath,
    // Released modules resolve internal sibling dependencies from GitHub
    // Packages, which is an opt-in profile because anonymous builds must not
    // collect 401s from it.
    "-Pgithub-packages",
    "clean",
    "deploy",
    "-DskipTests=false",
    "-DperformRelease=true",
  ];
}

export function createRealPublisher({ logger = console } = {}) {
  return {
    async deployParentDescriptor({ repoRoot, root, env }) {
      if (await artifactExistsOnGitHubPackages({ root, env })) {
        logger.log(
          `Parent build descriptor ${root.groupId}:${root.artifactId}:${root.version} already published; skipping.`
        );
        return;
      }
      logger.log(
        `Publishing root parent build descriptor ${root.groupId}:${root.artifactId}:${root.version}`
      );
      runMaven(repoRoot, parentDeployArgs(), env);
    },

    async deployModule(entry, version, { repoRoot, env }) {
      logger.log(`Building and publishing ${entry.id} ${version}`);
      runMaven(repoRoot, moduleDeployArgs(entry), env);
    },

    async ensureRelease({ tag, version, notes, name, repoRoot, env, repositoryUrl }) {
      const existing = await findExistingRelease({ tag, env });
      if (existing) {
        logger.log(`GitHub Release already exists for ${tag}: ${existing.html_url}`);
        return existing;
      }
      const token = env.GH_TOKEN || env.GITHUB_TOKEN;
      if (!token) {
        throw new Error("GH_TOKEN (GitHub App installation token) is required to create releases");
      }
      const releaseContext = {
        cwd: repoRoot,
        env: { ...process.env, ...env, GH_TOKEN: token },
        options: { repositoryUrl },
        branch: { name: "main" },
        nextRelease: {
          version: version || tag,
          gitTag: tag,
          gitHead: "HEAD",
          name: name || `Release ${tag}`,
          notes,
        },
        logger,
      };
      // Reuse the existing @semantic-release/github publisher for GitHub Releases.
      return semanticReleaseGithub.publish({}, releaseContext);
    },
  };
}
