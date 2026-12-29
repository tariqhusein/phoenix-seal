import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import test from "node:test";
import {
  buildReleasePlan,
  formatReleasePlan,
  formatReleaseTag,
  generateModuleReleaseNotes,
  loadReleaseConfig,
} from "../plan.mjs";
import { executeReleasePlan } from "../execute.mjs";
import { discoverModules } from "../maven.mjs";
import { moduleDeployArgs } from "../publisher.mjs";
import { commitFile, listMergedTags, runGit, tagExists } from "../git.mjs";
import {
  parsePom,
  setProjectVersion,
  getOwnProjectVersion,
  updateDependencyVersions,
} from "../xml.mjs";
import {
  commitAll,
  createFakePublisher,
  createTestRepo,
  updateModulePom,
  writeSourceChange,
} from "./helpers.mjs";

const helperDir = path.dirname(fileURLToPath(import.meta.url));
const repoRootActual = path.resolve(helperDir, "../../..");
const orchestratorPath = path.resolve(helperDir, "../orchestrator.mjs");

function assertNoBackupPoms(repoRoot) {
  const found = [];
  const walk = (dir) => {
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      if (entry.name === ".git" || entry.name === "node_modules") continue;
      const absolute = path.join(dir, entry.name);
      if (entry.isDirectory()) walk(absolute);
      else if (/versionsBackup|pom\.xml\.\d+$/.test(entry.name)) found.push(absolute);
    }
  };
  walk(repoRoot);
  assert.deepEqual(found, []);
}

function updateDependencyVersion(repoRoot, module, depId, newVersion) {
  updateModulePom(repoRoot, module, (xml) =>
    xml.replace(
      new RegExp(
        `(<artifactId>${depId.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}</artifactId>\\s*<version>)[^<]*(</version>)`
      ),
      `$1${newVersion}$2`
    )
  );
}

function planById(plan) {
  return Object.fromEntries(plan.modules.map((entry) => [entry.id, entry]));
}

test("1. only service-a source changes -> release only service-a", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(repo.repoRoot, "services/service-a", "Change.java", "class Change {}", "feat(service-a): add feature");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const entries = planById(plan);
  assert.equal(entries["service-a"].action, "RELEASE");
  assert.equal(entries["service-a"].currentVersion, "1.0.0");
  assert.equal(entries["service-a"].nextVersion, "1.1.0");
  assert.equal(entries["service-a"].releaseType, "minor");
  for (const id of ["contracts", "common", "service-b"]) {
    assert.equal(entries[id].action, "SKIP");
    assert.equal(entries[id].nextVersion, null);
  }
  assert.equal(plan.root.action, "NOT RELEASED");
});

test("2. only common source changes -> release only common", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(repo.repoRoot, "libs/common", "Common.java", "class Common {}", "fix(common): fix helper");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const entries = planById(plan);
  assert.equal(entries.common.action, "RELEASE");
  assert.equal(entries.common.nextVersion, "1.0.1");
  assert.equal(entries.common.releaseType, "patch");
  assert.equal(entries["service-a"].action, "SKIP");
  assert.equal(entries["service-b"].action, "SKIP");
  assert.equal(entries.contracts.action, "SKIP");
});

test("3. common released, dependent services remain unchanged", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(repo.repoRoot, "libs/common", "Common.java", "class Common {}", "feat(common): add utility");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const entries = planById(plan);
  assert.equal(entries.common.nextVersion, "1.1.0");
  assert.equal(entries["service-a"].action, "SKIP");
  assert.equal(entries["service-b"].action, "SKIP");
  assert.equal(entries["service-a"].dependencyChanges.length, 0);
  assert.equal(entries["service-b"].dependencyChanges.length, 0);
});

test("4/5. service-a explicitly updates common version -> service-a PATCH; service-b remains", async (t) => {
  const repo = createTestRepo(t);
  updateDependencyVersion(repo.repoRoot, repo.modules["service-a"], "common", "1.1.0");
  commitAll(repo.repoRoot, "chore(service-a): adopt common 1.1.0");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const entries = planById(plan);
  assert.equal(entries["service-a"].action, "RELEASE");
  assert.equal(entries["service-a"].nextVersion, "1.0.1");
  assert.equal(entries["service-a"].releaseType, "patch");
  assert.deepEqual(entries["service-a"].dependencyChanges, [
    {
      artifactId: "common",
      groupId: "io.phoenixseal",
      previousVersion: "1.0.0",
      version: "1.1.0",
    },
  ]);
  assert.equal(entries["service-b"].action, "SKIP");
  assert.equal(entries.common.action, "SKIP");
});

test("6. two services update the same shared dependency independently", async (t) => {
  const repo = createTestRepo(t);
  updateDependencyVersion(repo.repoRoot, repo.modules["service-a"], "common", "1.1.0");
  updateDependencyVersion(repo.repoRoot, repo.modules["service-b"], "common", "1.1.0");
  commitAll(repo.repoRoot, "chore: adopt common 1.1.0 in services");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const entries = planById(plan);
  assert.equal(entries["service-a"].action, "RELEASE");
  assert.equal(entries["service-a"].nextVersion, "1.0.1");
  assert.equal(entries["service-b"].action, "RELEASE");
  assert.equal(entries["service-b"].nextVersion, "1.0.1");
  assert.equal(entries.common.action, "SKIP");
});

test("7. source change plus dependency update -> one combined highest release", async (t) => {
  const repo = createTestRepo(t);
  updateDependencyVersion(repo.repoRoot, repo.modules["service-a"], "common", "1.1.0");
  writeSourceChange(
    repo.repoRoot,
    "services/service-a",
    "Feature.java",
    "class Feature {}",
    "feat(service-a): add feature while adopting common"
  );
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const entries = planById(plan);
  assert.equal(plan.releases.filter((entry) => entry.id === "service-a").length, 1);
  assert.equal(entries["service-a"].action, "RELEASE");
  assert.equal(entries["service-a"].semanticReleaseType, "minor");
  assert.equal(entries["service-a"].releaseType, "minor");
  assert.equal(entries["service-a"].nextVersion, "1.1.0");
  assert.equal(entries["service-a"].dependencyChanges.length, 1);
  assert.match(entries["service-a"].reason, /explicit internal dependency update/);
});

test("8. breaking change increments MAJOR independently", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(
    repo.repoRoot,
    "services/service-a",
    "Breaking.java",
    "class Breaking {}",
    "feat(service-a)!: replace protocol\n\nBREAKING CHANGE: old protocol removed"
  );
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const entries = planById(plan);
  assert.equal(entries["service-a"].action, "RELEASE");
  assert.equal(entries["service-a"].releaseType, "major");
  assert.equal(entries["service-a"].nextVersion, "2.0.0");
  assert.equal(entries["service-b"].action, "SKIP");
});

test("9. module with no relevant changes is skipped", async (t) => {
  const repo = createTestRepo(t);
  fs.appendFileSync(path.join(repo.repoRoot, "README.md"), "\nAdditional documentation.\n", "utf8");
  commitAll(repo.repoRoot, "docs: update readme");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.equal(plan.releases.length, 0);
  assert.ok(plan.modules.every((entry) => entry.action === "SKIP"));
});

function writeSquashCommit(repoRoot, modulePaths, subject, body) {
  for (const [index, modulePath] of modulePaths.entries()) {
    const target = path.join(repoRoot, ...modulePath.split("/"), "src", "main", `Squash${index}.java`);
    fs.mkdirSync(path.dirname(target), { recursive: true });
    fs.writeFileSync(target, `class Squash${index} {}`, "utf8");
  }
  return commitAll(repoRoot, `${subject}\n\n${body}`);
}

test("17. squash merge with non-conventional subject releases from conventional body bullets", async (t) => {
  const repo = createTestRepo(t);
  writeSquashCommit(
    repo.repoRoot,
    ["services/service-a", "services/service-b"],
    "Setup the whole stack locally (#10)",
    "* feat(service-a): run all services locally\n\nInfra/local stack:\n- Add compose service\n\n* fix(service-b): repair healthcheck"
  );
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const entries = planById(plan);
  assert.equal(entries["service-a"].action, "RELEASE");
  assert.equal(entries["service-a"].releaseType, "minor");
  assert.equal(entries["service-a"].nextVersion, "1.1.0");
  // Bullets carry no file set, so every module touched by the squash releases
  // at the highest bullet type: service-b's fix-only change bumps minor too.
  assert.equal(entries["service-b"].action, "RELEASE");
  assert.equal(entries["service-b"].releaseType, "minor");
  assert.equal(entries["service-b"].nextVersion, "1.1.0");
  for (const id of ["contracts", "common"]) {
    assert.equal(entries[id].action, "SKIP");
  }
});

test("18. squash merge without conventional content plans zero releases", async (t) => {
  const repo = createTestRepo(t);
  writeSquashCommit(
    repo.repoRoot,
    ["services/service-a"],
    "Setup the whole stack locally (#11)",
    "Bring the stack up under Compose.\n\nInfra/local stack:\n- Add compose service"
  );
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.equal(plan.releases.length, 0);
  assert.ok(plan.modules.every((entry) => entry.action === "SKIP"));
});

test("19. squash merge body bullets drive release notes, not the PR title", async (t) => {
  const repo = createTestRepo(t);
  writeSquashCommit(
    repo.repoRoot,
    ["services/service-a"],
    "Setup the whole stack locally (#12)",
    "* feat(service-a): run all services locally"
  );
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const publisher = createFakePublisher();
  await executeReleasePlan({
    repoRoot: repo.repoRoot,
    plan,
    publisher,
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });
  const releaseCalls = publisher.calls.filter((call) => call.type === "release");
  assert.equal(releaseCalls.length, 1);
  // The conventionalcommits writer renders "feat(service-a): run all services
  // locally" with the scope bolded and the type as a group heading.
  assert.match(releaseCalls[0].notes, /\*\*service-a:\*\* run all services locally/);
  assert.match(releaseCalls[0].notes, /### Features/);
  assert.doesNotMatch(releaseCalls[0].notes, /Setup the whole stack locally/);
});

test("20. conventional subject with BREAKING CHANGE footer still releases major after squash handling", async (t) => {
  const repo = createTestRepo(t);
  writeSquashCommit(
    repo.repoRoot,
    ["services/service-a"],
    "feat(service-a)!: replace protocol (#13)",
    "BREAKING CHANGE: old protocol removed"
  );
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const entries = planById(plan);
  assert.equal(entries["service-a"].action, "RELEASE");
  assert.equal(entries["service-a"].releaseType, "major");
  assert.equal(entries["service-a"].nextVersion, "2.0.0");
});

test("18b. fix-only squash bullet yields patch for the touched module", async (t) => {
  const repo = createTestRepo(t);
  writeSquashCommit(
    repo.repoRoot,
    ["services/service-a"],
    "Repair the release planner (#14)",
    "* fix(service-a): resolve planner regression"
  );
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const entries = planById(plan);
  assert.equal(entries["service-a"].action, "RELEASE");
  assert.equal(entries["service-a"].releaseType, "patch");
  assert.equal(entries["service-a"].nextVersion, "1.0.1");
});

test("10. root parent change does not automatically release modules", async (t) => {
  const repo = createTestRepo(t);
  const rootPomPath = path.join(repo.repoRoot, "pom.xml");
  const rootXml = fs.readFileSync(rootPomPath, "utf8");
  fs.writeFileSync(
    rootPomPath,
    rootXml.replace("</project>", "    <properties><parent.build.marker>changed</parent.build.marker></properties>\n</project>"),
    "utf8"
  );
  commitAll(repo.repoRoot, "chore: update root build configuration");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.equal(plan.releases.length, 0);
  assert.equal(plan.root.action, "NOT RELEASED");
  assert.equal(plan.root.currentVersion, "1.0.0");
});

test("10b. centrally parent-managed dependency version change does not release consumers", async (t) => {
  const repo = createTestRepo(t, {
    root: { properties: { "common.version": "1.0.0" } },
    modules: {
      contracts: {},
      common: {},
      "service-a": {
        dependencies: { common: "${common.version}", contracts: "1.0.0" },
      },
    },
  });
  const rootPomPath = path.join(repo.repoRoot, "pom.xml");
  const rootXml = fs.readFileSync(rootPomPath, "utf8");
  fs.writeFileSync(
    rootPomPath,
    rootXml.replace(
      "<common.version>1.0.0</common.version>",
      "<common.version>1.1.0</common.version>"
    ),
    "utf8"
  );
  commitAll(repo.repoRoot, "chore: bump central common property");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.equal(plan.releases.length, 0);
  assert.equal(planById(plan)["service-a"].dependencyChanges.length, 0);
});

test("10c. property-based explicit adoption in module POM is detected", async (t) => {
  const repo = createTestRepo(t, {
    modules: {
      contracts: {},
      common: {},
      "service-a": {
        properties: { "common.version": "1.0.0" },
        dependencies: { common: "${common.version}", contracts: "1.0.0" },
      },
    },
  });
  const module = repo.modules["service-a"];
  updateModulePom(repo.repoRoot, module, (xml) =>
    xml.replace("<common.version>1.0.0</common.version>", "<common.version>1.1.0</common.version>")
  );
  commitAll(repo.repoRoot, "chore(service-a): adopt common via module property");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const serviceA = planById(plan)["service-a"];
  assert.equal(serviceA.action, "RELEASE");
  assert.equal(serviceA.nextVersion, "1.0.1");
  assert.equal(serviceA.dependencyChanges[0].previousVersion, "1.0.0");
  assert.equal(serviceA.dependencyChanges[0].version, "1.1.0");
});

test("10d. dependencyManagement-based explicit adoption in module POM is detected", async (t) => {
  const repo = createTestRepo(t, {
    modules: {
      contracts: {},
      common: {},
      "service-a": {
        dependencies: { common: null, contracts: "1.0.0" },
        dependencyManagement: { common: "1.0.0" },
      },
    },
  });
  const module = repo.modules["service-a"];
  updateModulePom(repo.repoRoot, module, (xml) =>
    xml.replace(
      /(<artifactId>common<\/artifactId>\s*<version>)1\.0\.0(<\/version>)/,
      (_match, open, close) => `${open}1.1.0${close}`
    )
  );
  commitAll(repo.repoRoot, "chore(service-a): update managed common version");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const serviceA = planById(plan)["service-a"];
  assert.equal(serviceA.action, "RELEASE");
  assert.equal(serviceA.nextVersion, "1.0.1");
  assert.equal(serviceA.dependencyChanges[0].version, "1.1.0");
});

test("10e. switching from central property to module-local dependency version is detected", async (t) => {
  const repo = createTestRepo(t, {
    root: { properties: { "common.version": "1.0.0" } },
    modules: {
      contracts: {},
      common: {},
      "service-a": {
        dependencies: { common: "${common.version}", contracts: "1.0.0" },
      },
    },
  });
  updateModulePom(repo.repoRoot, repo.modules["service-a"], (xml) =>
    xml.replace(
      /(<artifactId>common<\/artifactId>\s*<version>)\$\{common\.version\}(<\/version>)/,
      (_match, open, close) => `${open}1.1.0${close}`
    )
  );
  commitAll(repo.repoRoot, "chore(service-a): pin local common version");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const serviceA = planById(plan)["service-a"];
  assert.equal(serviceA.action, "RELEASE");
  assert.equal(serviceA.nextVersion, "1.0.1");
  assert.equal(serviceA.dependencyChanges[0].previousVersion, "1.0.0");
  assert.equal(serviceA.dependencyChanges[0].version, "1.1.0");
});

test("11. multiple module releases share one run tag and combined release", async (t) => {
  const repo = createTestRepo(t, {
    modules: {
      contracts: { version: "1.0.0" },
      common: { version: "3.2.0", dependencies: { contracts: "1.0.0" } },
      "service-a": {
        version: "1.4.0",
        dependencies: { common: "3.2.0", contracts: "1.0.0" },
      },
      "service-b": {
        version: "2.1.0",
        dependencies: { common: "3.2.0", contracts: "1.0.0" },
      },
    },
  });
  writeSourceChange(repo.repoRoot, "libs/common", "Common.java", "class Common {}", "feat(common): add feature");
  writeSourceChange(repo.repoRoot, "services/service-a", "Fix.java", "class Fix {}", "fix(service-a): fix bug");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const entries = planById(plan);
  assert.deepEqual(
    plan.releases.map((entry) => [entry.id, entry.nextVersion]),
    [
      ["common", "3.3.0"],
      ["service-a", "1.4.1"],
    ]
  );
  assert.equal(entries.common.nextTag, undefined);
  assert.equal(entries["service-a"].nextTag, undefined);
  assert.match(plan.releaseTag, /^release-\d{4}-\d{2}-\d{2}-[0-9a-f]{7}$/);

  const publisher = createFakePublisher();
  const result = await executeReleasePlan({
    repoRoot: repo.repoRoot,
    plan,
    publisher,
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });
  const finalHead = runGit(repo.repoRoot, ["rev-parse", "HEAD"]).stdout;
  const runTag = formatReleaseTag(finalHead);
  assert.deepEqual(
    result.released.map((entry) => [entry.id, entry.version, entry.tag]),
    [
      ["common", "3.3.0", runTag],
      ["service-a", "1.4.1", runTag],
    ]
  );
  assert.equal(result.tag, runTag);
  assert.equal(getOwnProjectVersion(fs.readFileSync(path.join(repo.repoRoot, "libs/common/pom.xml"), "utf8")), "3.3.0");
  assert.equal(getOwnProjectVersion(fs.readFileSync(path.join(repo.repoRoot, "services/service-a/pom.xml"), "utf8")), "1.4.1");
  assert.equal(getOwnProjectVersion(fs.readFileSync(path.join(repo.repoRoot, "services/service-b/pom.xml"), "utf8")), "2.1.0");
  assert.equal(getOwnProjectVersion(fs.readFileSync(path.join(repo.repoRoot, "libs/contracts/pom.xml"), "utf8")), "1.0.0");
  assert.equal(getOwnProjectVersion(fs.readFileSync(path.join(repo.repoRoot, "pom.xml"), "utf8")), "1.0.0");
  const tags = listMergedTags(repo.repoRoot);
  assert.ok(tags.includes("v1.0.0"), "existing legacy tag must be preserved");
  assert.deepEqual(tags.filter((tag) => tag.startsWith("release-")), [runTag]);
  assert.ok(!tags.includes("common-v3.3.0"));
  assert.ok(!tags.includes("service-a-v1.4.1"));
  assert.ok(!tags.some((tag) => tag.startsWith("service-b-")));
  assert.equal(runGit(repo.repoRoot, ["rev-list", "-n", "1", runTag]).stdout, finalHead);
  const remoteTags = runGit(repo.repoRoot, ["ls-remote", "--tags", "origin"]).stdout;
  assert.match(remoteTags, new RegExp(`refs/tags/${runTag}`));
  assert.doesNotMatch(remoteTags, /common-v3\.3\.0/);
  assert.doesNotMatch(remoteTags, /service-a-v1\.4\.1/);
  const log = runGit(repo.repoRoot, ["log", "--format=%s", "-3"]).stdout.split(/\r?\n/);
  assert.equal(log[0], "chore(release): service-a 1.4.1 [skip ci]");
  assert.equal(log[1], "chore(release): common 3.3.0 [skip ci]");
  assert.equal(runGit(repo.repoRoot, ["status", "--porcelain"]).stdout, "");
  assertNoBackupPoms(repo.repoRoot);
  assert.equal(publisher.calls.filter((call) => call.type === "parent").length, 1);
  assert.deepEqual(publisher.deployOrder, ["common", "service-a"]);
  const releaseCalls = publisher.calls.filter((call) => call.type === "release");
  assert.equal(releaseCalls.length, 1);
  assert.equal(releaseCalls[0].tag, runTag);
  assert.match(releaseCalls[0].notes, /## common v3\.3\.0/);
  assert.match(releaseCalls[0].notes, /## service-a v1\.4\.1/);
  assert.match(releaseCalls[0].notes, /add feature/);
  assert.match(releaseCalls[0].notes, /fix bug/);
});

test("12. internal dependencies are published before consumers in same cycle", async (t) => {
  const repo = createTestRepo(t, {
    modules: {
      contracts: {},
      common: {},
      "service-a": {},
    },
  });
  writeSourceChange(repo.repoRoot, "libs/common", "NewApi.java", "class NewApi {}", "feat(common): add new API");
  updateDependencyVersion(repo.repoRoot, repo.modules["service-a"], "common", "1.1.0");
  commitAll(repo.repoRoot, "chore(service-a): adopt common 1.1.0");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.deepEqual(
    plan.releases.map((entry) => [entry.id, entry.nextVersion]),
    [
      ["common", "1.1.0"],
      ["service-a", "1.0.1"],
    ]
  );
  const publisher = createFakePublisher();
  await executeReleasePlan({
    repoRoot: repo.repoRoot,
    plan,
    publisher,
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });
  assert.deepEqual(publisher.deployOrder, ["common", "service-a"]);
  const serviceAPom = fs.readFileSync(path.join(repo.repoRoot, "services/service-a/pom.xml"), "utf8");
  assert.match(serviceAPom, /<artifactId>common<\/artifactId>\s*<version>1\.1\.0<\/version>/);
  assert.equal(getOwnProjectVersion(serviceAPom), "1.0.1");
});

test("13. release commits are excluded from release calculations", async (t) => {
  const repo = createTestRepo(t);
  const module = repo.modules["service-a"];
  updateModulePom(repo.repoRoot, module, (xml) => xml.replace("<version>1.0.0</version>", "<version>1.1.0</version>"));
  // Reset to a legacy baseline scenario where the release commit is not itself tagged.
  commitAll(repo.repoRoot, "chore(release): service-a 1.1.0 [skip ci]");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.equal(plan.releases.length, 0);
  assert.equal(planById(plan)["service-a"].action, "SKIP");

  // Also verify a normal release commit generated by execute does not loop.
  const repo2 = createTestRepo(t);
  writeSourceChange(repo2.repoRoot, "services/service-a", "Change.java", "class Change {}", "fix(service-a): repair");
  const firstPlan = await buildReleasePlan({ repoRoot: repo2.repoRoot });
  await executeReleasePlan({
    repoRoot: repo2.repoRoot,
    plan: firstPlan,
    publisher: createFakePublisher(),
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });
  const afterPlan = await buildReleasePlan({ repoRoot: repo2.repoRoot });
  assert.equal(afterPlan.releases.length, 0);
  assert.equal(afterPlan.modules.length, 4);
});

test("14. failed publishing does not silently mark module released", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(repo.repoRoot, "services/service-a", "Change.java", "class Change {}", "feat(service-a): change");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const publisher = createFakePublisher({ failOn: "service-a" });
  await assert.rejects(
    executeReleasePlan({
      repoRoot: repo.repoRoot,
      plan,
      publisher,
      env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
    }),
    /Publishing failed for service-a 1\.1\.0/
  );
  assert.equal(getOwnProjectVersion(fs.readFileSync(path.join(repo.repoRoot, "services/service-a/pom.xml"), "utf8")), "1.0.0");
  assert.deepEqual(listMergedTags(repo.repoRoot).filter((tag) => tag.startsWith("release-")), []);
  assert.equal(
    runGit(repo.repoRoot, ["log", "-1", "--format=%s"]).stdout,
    "feat(service-a): change"
  );
  assert.equal(runGit(repo.repoRoot, ["status", "--porcelain"]).stdout, "");
  assert.equal(publisher.calls.filter((call) => call.type === "release").length, 0);
  const remoteTags = runGit(repo.repoRoot, ["ls-remote", "--tags", "origin"]).stdout;
  assert.doesNotMatch(remoteTags, /refs\/tags\/release-/);
});

test("15. repeated workflow run does not create duplicate releases", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(repo.repoRoot, "services/service-a", "Change.java", "class Change {}", "fix(service-a): repair");
  const firstPlan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const publisher = createFakePublisher();
  const first = await executeReleasePlan({
    repoRoot: repo.repoRoot,
    plan: firstPlan,
    publisher,
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });
  assert.equal(first.released.length, 1);
  const headAfterFirst = runGit(repo.repoRoot, ["rev-parse", "HEAD"]).stdout;
  assert.equal(first.tag, formatReleaseTag(headAfterFirst));
  const releaseTagsAfterFirst = listMergedTags(repo.repoRoot).filter((tag) =>
    tag.startsWith("release-")
  );
  assert.deepEqual(releaseTagsAfterFirst, [first.tag]);
  const secondPlan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.equal(secondPlan.releases.length, 0);
  const second = await executeReleasePlan({
    repoRoot: repo.repoRoot,
    plan: secondPlan,
    publisher,
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });
  assert.equal(second.released.length, 0);
  assert.equal(runGit(repo.repoRoot, ["rev-parse", "HEAD"]).stdout, headAfterFirst);
  assert.deepEqual(
    listMergedTags(repo.repoRoot).filter((tag) => tag.startsWith("release-")),
    [first.tag]
  );
  assert.equal(publisher.calls.filter((call) => call.type === "release").length, 1);
});

test("16. concurrent/diverged remote is not overwritten; failed push rolls back local release", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(repo.repoRoot, "services/service-a", "Change.java", "class Change {}", "fix(service-a): repair");
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const publisher = createFakePublisher();

  const otherClone = path.join(repo.base, "other-clone");
  runGit(repo.base, ["clone", repo.remoteRoot, otherClone]);
  runGit(otherClone, ["config", "user.name", "Other User"]);
  runGit(otherClone, ["config", "user.email", "other@example.com"]);
  fs.writeFileSync(path.join(otherClone, "README.md"), "# Concurrent change\n", "utf8");
  runGit(otherClone, ["add", "-A"]);
  runGit(otherClone, ["commit", "-m", "docs: concurrent remote change"]);
  runGit(otherClone, ["push", "origin", "main"]);
  const remoteMainBefore = runGit(repo.remoteRoot, ["rev-parse", "refs/heads/main"]).stdout;

  await assert.rejects(
    executeReleasePlan({
      repoRoot: repo.repoRoot,
      plan,
      publisher,
      env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
    }),
    /Failed to push release commit\/tag/
  );
  assert.equal(runGit(repo.remoteRoot, ["rev-parse", "refs/heads/main"]).stdout, remoteMainBefore);
  assert.deepEqual(
    listMergedTags(repo.repoRoot).filter((tag) => tag.startsWith("release-")),
    []
  );
  assert.doesNotMatch(
    runGit(repo.repoRoot, ["ls-remote", "--tags", "origin"]).stdout,
    /refs\/tags\/release-/
  );
  assert.equal(getOwnProjectVersion(fs.readFileSync(path.join(repo.repoRoot, "services/service-a/pom.xml"), "utf8")), "1.0.0");
  assert.equal(runGit(repo.repoRoot, ["status", "--porcelain"]).stdout, "");
  assert.equal(publisher.calls.filter((call) => call.type === "release").length, 0);

  const workflow = fs.readFileSync(path.join(repoRootActual, ".github/workflows/release.yml"), "utf8");
  assert.match(workflow, /concurrency:[\s\S]*cancel-in-progress: false/);
  assert.doesNotMatch(workflow, /git push --force/);
});

test("15b. subsequent release resolves the latest release tag baseline and increments it", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(repo.repoRoot, "services/service-a", "Feature.java", "class Feature {}", "feat(service-a): add feature");
  const firstPlan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const first = await executeReleasePlan({
    repoRoot: repo.repoRoot,
    plan: firstPlan,
    publisher: createFakePublisher(),
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });
  assert.equal(tagExists(repo.repoRoot, first.tag), true);
  assert.equal(first.tag.startsWith("release-"), true);

  writeSourceChange(repo.repoRoot, "services/service-a", "Fix.java", "class Fix {}", "fix(service-a): repair");
  const secondPlan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const serviceA = planById(secondPlan)["service-a"];
  assert.equal(serviceA.baseline.kind, "release");
  assert.equal(serviceA.baseline.tag, first.tag);
  assert.equal(serviceA.currentVersion, "1.1.0");
  assert.equal(serviceA.nextVersion, "1.1.1");
  assert.equal(serviceA.nextTag, undefined);
  assert.equal(planById(secondPlan).common.action, "SKIP");
  assert.equal(secondPlan.root.action, "NOT RELEASED");

  const second = await executeReleasePlan({
    repoRoot: repo.repoRoot,
    plan: secondPlan,
    publisher: createFakePublisher(),
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });
  assert.equal(second.released.length, 1);
  assert.notEqual(second.tag, first.tag);
  assert.deepEqual(
    listMergedTags(repo.repoRoot)
      .filter((tag) => tag.startsWith("release-"))
      .sort(),
    [first.tag, second.tag].sort()
  );
  const remoteTags = runGit(repo.repoRoot, ["ls-remote", "--tags", "origin"]).stdout;
  assert.match(remoteTags, new RegExp(`refs/tags/${first.tag}`));
  assert.match(remoteTags, new RegExp(`refs/tags/${second.tag}`));
});

test("15c. publish failure on a later module rolls back the whole batch", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(
    repo.repoRoot,
    "libs/common",
    "Common.java",
    "class Common {}",
    "feat(common): add feature"
  );
  updateDependencyVersion(repo.repoRoot, repo.modules["service-a"], "common", "1.1.0");
  commitAll(repo.repoRoot, "chore(service-a): adopt common 1.1.0");
  const startingHead = runGit(repo.repoRoot, ["rev-parse", "HEAD"]).stdout;
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.deepEqual(
    plan.releases.map((entry) => [entry.id, entry.nextVersion]),
    [
      ["common", "1.1.0"],
      ["service-a", "1.0.1"],
    ]
  );

  const publisher = createFakePublisher({ failOn: "service-a" });
  await assert.rejects(
    executeReleasePlan({
      repoRoot: repo.repoRoot,
      plan,
      publisher,
      env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
    }),
    /Publishing failed for service-a 1\.0\.1/
  );
  assert.deepEqual(publisher.deployOrder, ["common", "service-a"]);
  assert.equal(
    runGit(repo.repoRoot, ["rev-parse", "HEAD"]).stdout,
    startingHead
  );
  assert.equal(
    runGit(repo.repoRoot, ["log", "-1", "--format=%s"]).stdout,
    "chore(service-a): adopt common 1.1.0"
  );
  assert.equal(
    getOwnProjectVersion(fs.readFileSync(path.join(repo.repoRoot, "libs/common/pom.xml"), "utf8")),
    "1.0.0"
  );
  const serviceAPom = fs.readFileSync(path.join(repo.repoRoot, "services/service-a/pom.xml"), "utf8");
  assert.equal(getOwnProjectVersion(serviceAPom), "1.0.0");
  assert.match(serviceAPom, /<artifactId>common<\/artifactId>\s*<version>1\.1\.0<\/version>/);
  assert.deepEqual(
    listMergedTags(repo.repoRoot).filter((tag) => tag.startsWith("release-")),
    []
  );
  assert.doesNotMatch(
    runGit(repo.repoRoot, ["ls-remote", "--tags", "origin"]).stdout,
    /refs\/tags\/release-/
  );
  assert.equal(publisher.calls.filter((call) => call.type === "release").length, 0);
  assert.equal(runGit(repo.repoRoot, ["status", "--porcelain"]).stdout, "");
});

test("15d. stale checkout resolves the release baseline from origin/main (single module)", async (t) => {
  const repo = createTestRepo(t);
  const staleHead = writeSourceChange(
    repo.repoRoot,
    "services/service-a",
    "Fix.java",
    "class Fix {}",
    "fix(service-a): repair"
  );
  const firstPlan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const first = await executeReleasePlan({
    repoRoot: repo.repoRoot,
    plan: firstPlan,
    publisher: createFakePublisher(),
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });
  assert.equal(first.released.length, 1);

  // Simulate a workflow re-run for the older push SHA: HEAD and local main
  // move back to the triggering commit, while origin/main still carries the
  // release tag at the later release commit.
  runGit(repo.repoRoot, ["reset", "--hard", staleHead]);
  assert.equal(runGit(repo.repoRoot, ["rev-parse", "HEAD"]).stdout, staleHead);
  assert.equal(
    runGit(repo.repoRoot, ["rev-parse", "refs/remotes/origin/main"]).stdout,
    runGit(repo.repoRoot, ["rev-list", "-n", "1", first.tag]).stdout
  );

  const stalePlan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.equal(stalePlan.releases.length, 0);
  assert.ok(stalePlan.modules.every((entry) => entry.action === "SKIP"));
  const serviceA = planById(stalePlan)["service-a"];
  assert.equal(serviceA.baseline.kind, "release");
  assert.equal(serviceA.baseline.tag, first.tag);
  assert.equal(serviceA.currentVersion, "1.0.0");
});

test("15e. stale checkout resolves the release baseline from origin/main (multi module with dependency update)", async (t) => {
  const repo = createTestRepo(t);
  const staleHead = writeSourceChange(
    repo.repoRoot,
    "libs/common",
    "Common.java",
    "class Common {}",
    "feat(common): add feature"
  );
  updateDependencyVersion(repo.repoRoot, repo.modules["service-a"], "common", "1.1.0");
  commitAll(repo.repoRoot, "chore(service-a): adopt common 1.1.0");
  const firstPlan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.deepEqual(
    firstPlan.releases.map((entry) => entry.id),
    ["common", "service-a"]
  );
  const first = await executeReleasePlan({
    repoRoot: repo.repoRoot,
    plan: firstPlan,
    publisher: createFakePublisher(),
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });
  assert.equal(first.released.length, 2);

  // Stale HEAD at the original feature commit: its POM still references the
  // old common version, and the release tag on origin/main is ahead of it.
  runGit(repo.repoRoot, ["reset", "--hard", staleHead]);
  const stalePlan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.equal(stalePlan.releases.length, 0);
  assert.ok(stalePlan.modules.every((entry) => entry.action === "SKIP"));
  assert.equal(planById(stalePlan)["service-a"].dependencyChanges.length, 0);
  assert.equal(planById(stalePlan)["common"].baseline.tag, first.tag);
});

test("15f. POM version drift against an ancestor release baseline throws", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(
    repo.repoRoot,
    "services/service-a",
    "Fix.java",
    "class Fix {}",
    "fix(service-a): repair"
  );
  const firstPlan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const first = await executeReleasePlan({
    repoRoot: repo.repoRoot,
    plan: firstPlan,
    publisher: createFakePublisher(),
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });
  updateModulePom(repo.repoRoot, repo.modules["service-a"], (xml) =>
    setProjectVersion(xml, "9.9.9", "services/service-a/pom.xml")
  );
  commitAll(repo.repoRoot, "chore(service-a): drift module version");
  await assert.rejects(
    buildReleasePlan({ repoRoot: repo.repoRoot }),
    new RegExp(
      `Module service-a POM version 9\\.9\\.9 does not match release baseline tag ${first.tag}`
    )
  );
});

test("15g. POM version drift on a diverged branch against release baseline throws", async (t) => {
  const repo = createTestRepo(t);
  const baseHead = writeSourceChange(
    repo.repoRoot,
    "services/service-a",
    "Fix.java",
    "class Fix {}",
    "fix(service-a): repair"
  );
  const firstPlan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const first = await executeReleasePlan({
    repoRoot: repo.repoRoot,
    plan: firstPlan,
    publisher: createFakePublisher(),
    env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
  });

  runGit(repo.repoRoot, ["reset", "--hard", baseHead]);
  updateModulePom(repo.repoRoot, repo.modules["service-a"], (xml) =>
    setProjectVersion(xml, "9.9.9", "services/service-a/pom.xml")
  );
  commitAll(repo.repoRoot, "chore(service-a): drift module version on branch");
  await assert.rejects(
    buildReleasePlan({ repoRoot: repo.repoRoot }),
    new RegExp(
      `Module service-a POM version 9\\.9\\.9 does not match release baseline tag ${first.tag}`
    )
  );
});

test("15h. POM version drift against a module tag baseline throws", async (t) => {
  const repo = createTestRepo(t);
  runGit(repo.repoRoot, ["tag", "service-a-v1.0.0"]);
  updateModulePom(repo.repoRoot, repo.modules["service-a"], (xml) =>
    setProjectVersion(xml, "2.0.0", "services/service-a/pom.xml")
  );
  commitAll(repo.repoRoot, "chore(service-a): drift module version");
  await assert.rejects(
    buildReleasePlan({ repoRoot: repo.repoRoot }),
    /Module service-a POM version 2\.0\.0 does not match latest release tag service-a-v1\.0\.0/
  );
});

test("15i. pre-existing release tag is preserved when the tag-ownership guard rolls back", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(
    repo.repoRoot,
    "services/service-a",
    "Change.java",
    "class Change {}",
    "fix(service-a): repair"
  );
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const startingHead = runGit(repo.repoRoot, ["rev-parse", "HEAD"]).stdout;
  const fixedNow = new Date("2026-12-26T12:00:00Z");

  const savedAuthorDate = process.env.GIT_AUTHOR_DATE;
  const savedCommitterDate = process.env.GIT_COMMITTER_DATE;
  process.env.GIT_AUTHOR_DATE = "2026-01-01T00:00:00Z";
  process.env.GIT_COMMITTER_DATE = "2026-01-01T00:00:00Z";
  t.after(() => {
    if (savedAuthorDate === undefined) delete process.env.GIT_AUTHOR_DATE;
    else process.env.GIT_AUTHOR_DATE = savedAuthorDate;
    if (savedCommitterDate === undefined) delete process.env.GIT_COMMITTER_DATE;
    else process.env.GIT_COMMITTER_DATE = savedCommitterDate;
  });

  const depVersionUpdates = new Map(
    plan.modules.map((entry) => [
      entry.id,
      entry.nextVersion || entry.currentVersion,
    ])
  );
  const entry = plan.releases.find((item) => item.id === "service-a");
  const pomPath = path.join(repo.repoRoot, "services/service-a/pom.xml");
  const originalXml = fs.readFileSync(pomPath, "utf8");
  const nextXml = updateDependencyVersions(
    setProjectVersion(originalXml, entry.nextVersion, entry.pomPath),
    depVersionUpdates
  );
  fs.writeFileSync(pomPath, nextXml, "utf8");
  const predictedFinalHead = commitFile(
    repo.repoRoot,
    entry.pomPath,
    `chore(release): ${entry.artifactId} ${entry.nextVersion} [skip ci]`
  );
  const preexistingTag = formatReleaseTag(predictedFinalHead, fixedNow);
  runGit(repo.repoRoot, ["tag", "-a", preexistingTag, "-m", "preexisting release tag"]);
  runGit(repo.repoRoot, ["reset", "--hard", startingHead]);
  assert.equal(tagExists(repo.repoRoot, preexistingTag), true);

  const publisher = createFakePublisher();
  await assert.rejects(
    executeReleasePlan({
      repoRoot: repo.repoRoot,
      plan,
      publisher,
      env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
      now: fixedNow,
    }),
    /already exists/
  );
  assert.equal(getOwnProjectVersion(fs.readFileSync(pomPath, "utf8")), "1.0.0");
  assert.equal(runGit(repo.repoRoot, ["rev-parse", "HEAD"]).stdout, startingHead);
  assert.equal(tagExists(repo.repoRoot, preexistingTag), true);
  assert.equal(
    runGit(repo.repoRoot, ["rev-list", "-n", "1", preexistingTag]).stdout,
    predictedFinalHead
  );
  assert.doesNotMatch(
    runGit(repo.repoRoot, ["ls-remote", "--tags", "origin"]).stdout,
    new RegExp(`refs/tags/${preexistingTag}`)
  );
  assert.equal(publisher.calls.filter((call) => call.type === "release").length, 0);
  assert.equal(runGit(repo.repoRoot, ["status", "--porcelain"]).stdout, "");
});

test("15j. post-push release creation failure keeps local state aligned with the pushed release", async (t) => {
  const repo = createTestRepo(t);
  const startingHead = writeSourceChange(
    repo.repoRoot,
    "services/service-a",
    "Change.java",
    "class Change {}",
    "fix(service-a): repair"
  );
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const publisher = createFakePublisher({ failOn: "release" });
  await assert.rejects(
    executeReleasePlan({
      repoRoot: repo.repoRoot,
      plan,
      publisher,
      env: { GITHUB_REPOSITORY: "tariqhusein/phoenix-seal" },
    }),
    /simulated GitHub Release failure/
  );
  const finalHead = runGit(repo.repoRoot, ["rev-parse", "HEAD"]).stdout;
  assert.notEqual(finalHead, startingHead);
  const runTag = formatReleaseTag(finalHead);
  assert.equal(tagExists(repo.repoRoot, runTag), true);
  assert.equal(
    getOwnProjectVersion(fs.readFileSync(path.join(repo.repoRoot, "services/service-a/pom.xml"), "utf8")),
    "1.0.1"
  );
  assert.equal(
    runGit(repo.remoteRoot, ["rev-parse", "refs/heads/main"]).stdout,
    finalHead
  );
  assert.match(
    runGit(repo.repoRoot, ["ls-remote", "--tags", "origin"]).stdout,
    new RegExp(`refs/tags/${runTag}`)
  );
  assert.equal(runGit(repo.repoRoot, ["status", "--porcelain"]).stdout, "");
  assert.equal(publisher.calls.filter((call) => call.type === "release").length, 1);
});

test("15k. stale checkout resolves module-tag fallback baselines from origin/main", async (t) => {
  const repo = createTestRepo(t);
  const staleHead = writeSourceChange(
    repo.repoRoot,
    "services/service-a",
    "Feature.java",
    "class Feature {}",
    "feat(service-a): add feature"
  );
  fs.appendFileSync(
    path.join(repo.repoRoot, "README.md"),
    "\nModule released on main.\n",
    "utf8"
  );
  commitAll(repo.repoRoot, "docs: record module release");
  runGit(repo.repoRoot, [
    "tag",
    "-a",
    "service-a-v1.0.0",
    "-m",
    "Release service-a 1.0.0",
  ]);
  runGit(repo.repoRoot, ["push", "origin", "main"]);
  runGit(repo.repoRoot, ["push", "origin", "service-a-v1.0.0"]);
  runGit(repo.repoRoot, ["reset", "--hard", staleHead]);

  assert.equal(
    listMergedTags(repo.repoRoot).includes("service-a-v1.0.0"),
    false
  );
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  assert.equal(plan.releases.length, 0);
  assert.ok(plan.modules.every((entry) => entry.action === "SKIP"));
  const serviceA = planById(plan)["service-a"];
  assert.equal(serviceA.baseline.kind, "module");
  assert.equal(serviceA.baseline.tag, "service-a-v1.0.0");
});

test("15l. module-tag baseline with unreadable POM still rejects version drift", async (t) => {
  const repo = createTestRepo(t);
  const pomPath = path.join(repo.repoRoot, "services/service-a/pom.xml");
  const originalPom = fs.readFileSync(pomPath, "utf8");
  fs.unlinkSync(pomPath);
  const tagCommit = commitAll(
    repo.repoRoot,
    "chore: remove service-a pom temporarily"
  );
  runGit(repo.repoRoot, [
    "tag",
    "-a",
    "service-a-v1.0.0",
    "-m",
    "Release service-a 1.0.0",
    tagCommit,
  ]);
  runGit(repo.repoRoot, ["push", "origin", "main"]);
  runGit(repo.repoRoot, ["push", "origin", "service-a-v1.0.0"]);

  fs.writeFileSync(
    pomPath,
    setProjectVersion(originalPom, "2.0.0", "services/service-a/pom.xml"),
    "utf8"
  );
  commitAll(
    repo.repoRoot,
    "feat(service-a): restore module with drifted version"
  );
  await assert.rejects(
    buildReleasePlan({ repoRoot: repo.repoRoot }),
    /Module service-a POM version 2\.0\.0 does not match latest release tag service-a-v1\.0\.0/
  );
});

test("release notes tolerate non-URL local remotes", async (t) => {
  const repo = createTestRepo(t);
  runGit(repo.repoRoot, ["remote", "set-url", "origin", "/tmp/local-remote.git"]);
  writeSourceChange(
    repo.repoRoot,
    "services/service-a",
    "Feature.java",
    "class Feature {}",
    "feat(service-a): add feature"
  );
  const plan = await buildReleasePlan({ repoRoot: repo.repoRoot });
  const notes = await generateModuleReleaseNotes({
    repoRoot: repo.repoRoot,
    entry: planById(plan)["service-a"],
    config: loadReleaseConfig(repo.repoRoot),
    releaseTag: plan.releaseTag,
  });
  assert.match(notes, /add feature/);
});

test("dry-run produces transparent plan and changes nothing", async (t) => {
  const repo = createTestRepo(t);
  writeSourceChange(repo.repoRoot, "services/service-a", "Change.java", "class Change {}", "feat(service-a): feature");
  const beforeHead = runGit(repo.repoRoot, ["rev-parse", "HEAD"]).stdout;
  const beforeTags = listMergedTags(repo.repoRoot).sort();
  const beforePom = fs.readFileSync(path.join(repo.repoRoot, "services/service-a/pom.xml"), "utf8");
  const run = spawnSync(
    process.execPath,
    [orchestratorPath, "--dry-run", "--repo", repo.repoRoot],
    { encoding: "utf8" }
  );
  assert.equal(run.status, 0, run.stderr);
  assert.match(run.stdout, /Independent release analysis/);
  assert.match(run.stdout, /Release tag preview: release-\d{4}-\d{2}-\d{2}-[0-9a-f]{7}/);
  assert.match(run.stdout, /service-a[\s\S]*Current version: 1\.0\.0[\s\S]*Next version:\s+1\.1\.0[\s\S]*Action:\s+RELEASE/);
  assert.match(run.stdout, /root-parent \(root-parent\)[\s\S]*Action:\s+NOT RELEASED/);
  assert.match(run.stdout, /Dry run: 1 module release\(s\) planned/);
  assert.equal(runGit(repo.repoRoot, ["rev-parse", "HEAD"]).stdout, beforeHead);
  assert.deepEqual(listMergedTags(repo.repoRoot).sort(), beforeTags);
  assert.equal(fs.readFileSync(path.join(repo.repoRoot, "services/service-a/pom.xml"), "utf8"), beforePom);
  assert.equal(runGit(repo.repoRoot, ["status", "--porcelain"]).stdout, "");

  const jsonRun = spawnSync(
    process.execPath,
    [orchestratorPath, "--dry-run", "--json", "--repo", repo.repoRoot],
    { encoding: "utf8" }
  );
  assert.equal(jsonRun.status, 0, jsonRun.stderr);
  const summary = JSON.parse(jsonRun.stdout);
  assert.equal(summary.releaseTagPreview, formatReleaseTag(beforeHead));
  assert.equal(summary.modules.find((entry) => entry.id === "service-a").nextVersion, "1.1.0");
  assert.equal("releaseTag" in summary, false);
});

test("targeted POM update changes only the module version and preserves formatting", () => {
  const pom = fs.readFileSync(path.join(repoRootActual, "services/gateway/pom.xml"), "utf8");
  const updated = setProjectVersion(pom, "9.8.7", "services/gateway/pom.xml");
  const before = parsePom(pom);
  const after = parsePom(updated);
  assert.equal(after.version, "9.8.7");
  assert.equal(after.artifactId, before.artifactId);
  assert.equal(after.parent.version, before.parent.version);
  assert.deepEqual(after.dependencies, before.dependencies);
  assert.equal(
    updated.replace("<version>9.8.7</version>", `<version>${before.version}</version>`),
    pom
  );
  assert.match(updated, /\r\n|\n/);
});

test("actual repository module inventory, graph, and parent strategy", () => {
  const discovery = discoverModules(repoRootActual);
  const ids = discovery.modules.map((module) => module.id);
  assert.ok(ids.includes("contracts"));
  assert.ok(ids.includes("common"));
  assert.ok(ids.includes("gateway"));
  assert.ok(ids.includes("media-service"));
  assert.ok(ids.includes("retention-worker"));
  assert.equal(discovery.modules.length, 11);
  assert.equal(discovery.root.artifactId, "phoenix-seal-platform");
  assert.equal(discovery.root.version, "1.0.0");
  assert.equal(discovery.root.pom.packaging, "pom");
  assert.ok(!ids.includes("phoenix-seal-platform"));
  assert.deepEqual([...discovery.graph.get("contracts")], []);
  assert.ok(discovery.graph.get("common").has("contracts"));
  for (const service of [
    "gateway",
    "key-service",
    "user-service",
    "conversation-service",
    "message-service",
    "notification-service",
    "presence-service",
    "retention-worker",
    "media-service",
  ]) {
    assert.ok(discovery.graph.get(service).has("common"), `${service} should depend on common`);
    assert.ok(discovery.graph.get(service).has("contracts"), `${service} should depend on contracts`);
  }
  // Shared modules must be built and published before every consumer:
  // the release executor follows discovery.modules order.
  const order = discovery.modules.map((module) => module.id);
  assert.ok(
    order.indexOf("contracts") < order.indexOf("common"),
    "contracts must be built before common"
  );
  for (const id of order) {
    if (id === "contracts" || id === "common") continue;
    assert.ok(
      order.indexOf("contracts") < order.indexOf(id),
      `contracts must be built before ${id}`
    );
    assert.ok(
      order.indexOf("common") < order.indexOf(id),
      `common must be built before ${id}`
    );
  }
  for (const module of discovery.modules) {
    // Versions move independently as releases run, so assert each module pins
    // its own concrete version instead of comparing against a hard-coded value.
    assert.equal(getOwnProjectVersion(module.xml, module.pomPath), module.pom.version);
    assert.ok(module.xml.includes(`<version>${module.pom.version}</version>`));
    assert.ok(
      !module.xml.includes("${project.version}"),
      `${module.id} must not use reactor-coupled project version expressions`
    );
  }
  const config = loadReleaseConfig(repoRootActual);
  assert.equal(config.analyzerConfig.preset, "conventionalcommits");
  assert.equal(config.notesConfig.preset, "conventionalcommits");
});

test("independent module deploy activates the GitHub Packages profile", () => {
  const args = moduleDeployArgs({ pomPath: "libs/common/pom.xml" });
  assert.ok(
    args.includes("-Pgithub-packages"),
    "released modules must resolve published sibling dependencies from GitHub Packages"
  );
  assert.ok(args.includes("deploy"));
  assert.equal(args[args.indexOf("-f") + 1], "libs/common/pom.xml");
});

test("workflow uses GitHub App, direct main commits, and preserves CI", () => {
  const workflow = fs.readFileSync(path.join(repoRootActual, ".github/workflows/release.yml"), "utf8");
  assert.match(workflow, /actions\/create-github-app-token/);
  assert.match(workflow, /vars\.RELEASE_APP_ID/);
  assert.match(workflow, /secrets\.RELEASE_APP_PRIVATE_KEY/);
  assert.match(workflow, /token:\s+\$\{\{\s*github\.event_name == 'push' && steps\.app-token\.outputs\.token \|\| secrets\.GITHUB_TOKEN\s*\}\}/);
  assert.match(workflow, /GH_TOKEN:\s+\$\{\{\s*steps\.app-token\.outputs\.token\s*\}\}/);
  assert.match(workflow, /permission-contents:\s+write/);
  assert.match(workflow, /fetch-depth:\s*0/);
  assert.match(workflow, /node-version:\s*'22'/);
  assert.match(workflow, /java-version:\s*'21'/);
  assert.match(workflow, /npm ci --ignore-scripts/);
  assert.match(workflow, /node scripts\/release\/orchestrator\.mjs --execute/);
  assert.doesNotMatch(workflow, /Create release version PR/);
  assert.doesNotMatch(workflow, /semantic-release/);
});
