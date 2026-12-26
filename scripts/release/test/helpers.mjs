import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { runGit } from "../git.mjs";

const helperDir = path.dirname(fileURLToPath(import.meta.url));
const realReleaseConfig = path.resolve(helperDir, "../../../.releaserc.json");

function xmlEscape(value) {
  return String(value)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;");
}

function renderProperties(properties) {
  const entries = Object.entries(properties || {});
  if (entries.length === 0) return "";
  return `    <properties>\n${entries
    .map(([key, value]) => `        <${key}>${xmlEscape(value)}</${key}>`)
    .join("\n")}\n    </properties>\n`;
}

function renderDependencyList(dependencies, internalGroupId = "io.phoenixseal") {
  const entries = Object.entries(dependencies || {});
  if (entries.length === 0) return "";
  return entries
    .map(([artifactId, version]) => {
      const groupId = artifactId.includes(":")
        ? artifactId.split(":")[0]
        : internalGroupId;
      const id = artifactId.includes(":")
        ? artifactId.split(":")[1]
        : artifactId;
      const versionXml =
        version === null || version === undefined
          ? ""
          : `\n            <version>${xmlEscape(version)}</version>`;
      return `        <dependency>\n            <groupId>${groupId}</groupId>\n            <artifactId>${id}</artifactId>${versionXml}\n        </dependency>`;
    })
    .join("\n");
}

function renderDependencyManagement(dependencies) {
  const entries = Object.entries(dependencies || {});
  if (entries.length === 0) return "";
  return `    <dependencyManagement>\n        <dependencies>\n${renderDependencyList(
    dependencies
  )
    .split("\n")
    .map((line) => (line ? `    ${line}` : line))
    .join("\n")}\n        </dependencies>\n    </dependencyManagement>\n`;
}

function defaultPathFor(id) {
  if (id === "contracts" || id === "common") return `libs/${id}`;
  return `services/${id}`;
}

function defaultDependenciesFor(id, moduleVersions) {
  if (id === "contracts") return {};
  if (id === "common") return { contracts: moduleVersions.contracts || "1.0.0" };
  return {
    common: moduleVersions.common || "1.0.0",
    contracts: moduleVersions.contracts || "1.0.0",
  };
}

function relativeParentPath(modulePath) {
  const depth = modulePath.split("/").length;
  return `${"../".repeat(depth)}pom.xml`;
}

export function renderModulePom({
  id,
  path: modulePath,
  version = "1.0.0",
  parentVersion = "1.0.0",
  rootArtifactId = "root-parent",
  dependencies,
  dependencyManagement,
  properties,
}) {
  const deps = dependencies || {};
  return `<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>io.phoenixseal</groupId>
        <artifactId>${rootArtifactId}</artifactId>
        <version>${parentVersion}</version>
        <relativePath>${relativeParentPath(modulePath)}</relativePath>
    </parent>
    <artifactId>${id}</artifactId>
    <version>${version}</version>
    <name>${id}</name>
${renderProperties(properties)}    <dependencies>
${renderDependencyList(deps)}    </dependencies>
${renderDependencyManagement(dependencyManagement)}</project>
`;
}

export function renderRootPom({
  artifactId = "root-parent",
  version = "1.0.0",
  modules,
  properties,
  dependencyManagement,
}) {
  return `<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <groupId>io.phoenixseal</groupId>
    <artifactId>${artifactId}</artifactId>
    <version>${version}</version>
    <packaging>pom</packaging>
${renderProperties(properties)}    <modules>
${modules.map((module) => `        <module>${module.path}</module>`).join("\n")}
    </modules>
${renderDependencyManagement(dependencyManagement)}</project>
`;
}

export function normalizeModules(modulesInput, rootConfig = {}) {
  const modules = {};
  for (const [id, config] of Object.entries(modulesInput)) {
    modules[id] = {
      id,
      path: config.path || defaultPathFor(id),
      ...config,
    };
  }
  const versions = Object.fromEntries(
    Object.entries(modules).map(([id, module]) => [id, module.version || "1.0.0"])
  );
  for (const module of Object.values(modules)) {
    if (!module.dependencies) {
      module.dependencies = defaultDependenciesFor(module.id, versions);
    }
    module.version = module.version || "1.0.0";
    module.parentVersion = rootConfig.version || "1.0.0";
    module.rootArtifactId = rootConfig.artifactId || "root-parent";
  }
  return modules;
}

export function writeModulePom(repoRoot, module) {
  const file = path.join(repoRoot, ...module.path.split("/"), "pom.xml");
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, renderModulePom(module), "utf8");
  return file;
}

export function writeRootPom(repoRoot, rootConfig, modules) {
  const rootPom = renderRootPom({
    ...rootConfig,
    modules: Object.values(modules),
  });
  fs.writeFileSync(path.join(repoRoot, "pom.xml"), rootPom, "utf8");
  return rootPom;
}

export function createTestRepo(
  t,
  {
    modules: modulesInput = {
      contracts: {},
      common: {},
      "service-a": {},
      "service-b": {},
    },
    root = {},
    initialCommitMessage = "chore: initial baseline",
    initialTag = "v1.0.0",
    push = true,
  } = {}
) {
  const base = fs.mkdtempSync(path.join(os.tmpdir(), "phoenix-release-test-"));
  const repoRoot = path.join(base, "repo");
  const remoteRoot = path.join(base, "remote.git");
  fs.mkdirSync(repoRoot, { recursive: true });

  const modules = normalizeModules(modulesInput, root);
  writeRootPom(repoRoot, { ...root, version: root.version || "1.0.0" }, modules);
  for (const module of Object.values(modules)) {
    writeModulePom(repoRoot, module);
  }
  fs.copyFileSync(realReleaseConfig, path.join(repoRoot, ".releaserc.json"));
  fs.writeFileSync(
    path.join(repoRoot, "package.json"),
    JSON.stringify({ name: "phoenix-release-test", private: true }, null, 2),
    "utf8"
  );
  fs.writeFileSync(path.join(repoRoot, "README.md"), "# Test repo\n", "utf8");

  runGit(repoRoot, ["init", "-b", "main"]);
  runGit(repoRoot, ["config", "user.name", "Test User"]);
  runGit(repoRoot, ["config", "user.email", "test@example.com"]);
  runGit(repoRoot, ["add", "-A"]);
  runGit(repoRoot, ["commit", "-m", initialCommitMessage]);
  if (initialTag) {
    runGit(repoRoot, ["tag", initialTag]);
  }

  runGit(base, ["init", "--bare", remoteRoot]);
  runGit(remoteRoot, ["symbolic-ref", "HEAD", "refs/heads/main"]);
  runGit(repoRoot, ["remote", "add", "origin", remoteRoot]);
  if (push) {
    runGit(repoRoot, ["push", "-u", "origin", "main"]);
    if (initialTag) runGit(repoRoot, ["push", "origin", initialTag]);
  }

  const cleanup = () => {
    fs.rmSync(base, { recursive: true, force: true });
  };
  if (t && typeof t.after === "function") t.after(cleanup);

  return {
    base,
    repoRoot,
    remoteRoot,
    modules,
    cleanup,
  };
}

export function commitAll(repoRoot, message) {
  runGit(repoRoot, ["add", "-A"]);
  runGit(repoRoot, ["commit", "-m", message]);
  return runGit(repoRoot, ["rev-parse", "HEAD"]).stdout;
}

export function writeSourceChange(repoRoot, modulePath, fileName, content, message) {
  const target = path.join(repoRoot, ...modulePath.split("/"), "src", "main", fileName);
  fs.mkdirSync(path.dirname(target), { recursive: true });
  fs.writeFileSync(target, content, "utf8");
  return commitAll(repoRoot, message);
}

export function updateModulePom(repoRoot, module, mutator) {
  const modulePomPath = path.join(repoRoot, ...module.path.split("/"), "pom.xml");
  const current = fs.readFileSync(modulePomPath, "utf8");
  const updated = mutator(current, module);
  fs.writeFileSync(modulePomPath, updated, "utf8");
  return modulePomPath;
}

export function createFakePublisher({ failOn } = {}) {
  const calls = [];
  const deployOrder = [];
  return {
    calls,
    deployOrder,
    async deployParentDescriptor(context) {
      calls.push({ type: "parent", version: context.root.version });
      if (failOn === "parent") throw new Error("simulated parent publish failure");
    },
    async deployModule(entry, version) {
      calls.push({ type: "module", id: entry.id, version });
      deployOrder.push(entry.id);
      if (failOn === entry.id || (typeof failOn === "function" && failOn(entry))) {
        throw new Error(`simulated publish failure for ${entry.id}`);
      }
    },
    async ensureRelease({ tag, version, notes, name, modules }) {
      calls.push({
        type: "release",
        tag,
        version,
        notes,
        name,
        modules,
      });
      if (failOn === "release") {
        throw new Error("simulated GitHub Release failure");
      }
      return { tag, name: name || `Release ${tag}` };
    },
  };
}
