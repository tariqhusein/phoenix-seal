#!/usr/bin/env node
import path from "node:path";
import { fileURLToPath } from "node:url";
import { buildReleasePlan, formatReleasePlan } from "./plan.mjs";
import { executeReleasePlan } from "./execute.mjs";
import { createRealPublisher } from "./publisher.mjs";

function parseArgs(argv) {
  const options = {
    mode: "dry-run",
    repoRoot: process.cwd(),
    json: false,
  };
  for (let index = 0; index < argv.length; index += 1) {
    const arg = argv[index];
    if (arg === "--dry-run") {
      options.mode = "dry-run";
    } else if (arg === "--execute") {
      options.mode = "execute";
    } else if (arg === "--json") {
      options.json = true;
    } else if (arg === "--repo") {
      index += 1;
      if (!argv[index]) throw new Error("--repo requires a directory path");
      options.repoRoot = path.resolve(argv[index]);
    } else if (arg === "--help" || arg === "-h") {
      options.help = true;
    } else {
      throw new Error(`Unknown argument: ${arg}`);
    }
  }
  return options;
}

function printHelp() {
  console.log(`Usage: node scripts/release/orchestrator.mjs [options]

Options:
  --dry-run        Analyze and print the independent release plan (default).
  --execute        Run the release plan: update POMs, publish modules, commit/tag,
                   and create GitHub Releases. Requires clean tree and credentials.
  --repo <path>    Repository root (default: current working directory).
  --json           Print the plan as JSON (dry-run only).
  --help           Show this help.
`);
}

function jsonSummary(plan) {
  return {
    releaseTagPreview: plan.releaseTag,
    modules: plan.modules.map((entry) => ({
      id: entry.id,
      path: entry.path,
      currentVersion: entry.currentVersion,
      nextVersion: entry.nextVersion,
      releaseType: entry.releaseType,
      reason: entry.reason,
      action: entry.action,
      baseline: entry.baseline
        ? { kind: entry.baseline.kind, tag: entry.baseline.tag }
        : null,
      dependencyChanges: entry.dependencyChanges,
      commits: entry.commits.map((commit) => commit.hash),
    })),
    rootParent: {
      artifactId: plan.root.artifactId,
      currentVersion: plan.root.currentVersion,
      action: plan.root.action,
      reason: plan.root.reason,
    },
  };
}

export async function main(argv = process.argv.slice(2), env = process.env) {
  const options = parseArgs(argv);
  if (options.help) {
    printHelp();
    return 0;
  }

  const plan = await buildReleasePlan({ repoRoot: options.repoRoot });
  if (options.mode === "dry-run") {
    if (options.json) {
      console.log(JSON.stringify(jsonSummary(plan), null, 2));
    } else {
      console.log(formatReleasePlan(plan));
      console.log("");
      console.log(
        plan.releases.length === 0
          ? "No releases required."
          : `Dry run: ${plan.releases.length} module release(s) planned; no files, commits, tags, artifacts, or GitHub Releases were changed.`
      );
    }
    return 0;
  }

  console.log(formatReleasePlan(plan));
  console.log("");
  const result = await executeReleasePlan({
    repoRoot: options.repoRoot,
    plan,
    publisher: createRealPublisher(),
    env,
  });
  console.log(
    result.released.length === 0
      ? "No independent releases required."
      : `Released ${result.released.length} module(s): ${result.released
          .map((entry) => `${entry.id}@${entry.version}`)
          .join(", ")}${result.tag ? ` (release tag ${result.tag})` : ""}`
  );
  return 0;
}

const invokedPath = process.argv[1] ? path.resolve(process.argv[1]) : null;
const thisPath = fileURLToPath(import.meta.url);
if (invokedPath && invokedPath.toLowerCase() === thisPath.toLowerCase()) {
  main().then(
    (code) => {
      if (code !== 0) process.exitCode = code;
    },
    (error) => {
      console.error(error?.stack || String(error));
      process.exitCode = 1;
    }
  );
}
