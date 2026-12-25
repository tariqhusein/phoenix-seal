import fs from "node:fs";
import path from "node:path";
import { parsePom } from "./xml.mjs";
import { isValidVersion } from "./semver.mjs";

export function toPosix(value) {
  return value.replaceAll("\\", "/");
}

function normalizeModulePath(modulePath) {
  return toPosix(modulePath)
    .replace(/^\.\//, "")
    .replace(/\/+$/, "");
}

function parentPathFor(modulePath, pom) {
  if (!pom.parent) return null;
  const relative = pom.parent.relativePath;
  if (relative === "") return null;
  const base = relative === null || relative === undefined ? "../pom.xml" : relative;
  let resolved = path.posix.normalize(
    path.posix.join(path.posix.dirname(modulePath), toPosix(base))
  );
  if (resolved.endsWith("/")) resolved += "pom.xml";
  return resolved;
}

export function loadPomChain(modulePath, pomText, readPom) {
  const chain = [];
  const seen = new Set();
  let currentPath = /\.xml$/i.test(modulePath)
    ? modulePath
    : `${modulePath.replace(/\/+$/, "")}/pom.xml`;
  let currentText = pomText;
  while (currentText && !seen.has(currentPath)) {
    seen.add(currentPath);
    const pom = parsePom(currentText, currentPath);
    chain.push({ path: currentPath, pom, xmlText: currentText });
    const nextPath = parentPathFor(currentPath, pom);
    if (!nextPath) break;
    currentText = readPom(nextPath);
    currentPath = nextPath;
  }
  return chain;
}

export function readPomFromDisk(repoRoot) {
  return (filePath) => {
    const absolute = path.join(repoRoot, ...filePath.split("/"));
    if (!fs.existsSync(absolute)) return null;
    return fs.readFileSync(absolute, "utf8");
  };
}

export function readPomResult(result) {
  return (filePath) => result(filePath);
}

function resolveValue(expression, context) {
  if (expression === null || expression === undefined) return null;
  let current = String(expression).trim();
  for (let depth = 0; depth < 20; depth += 1) {
    let unresolved = false;
    const next = current.replace(/\$\{([^{}]+)\}/g, (match, key) => {
      if (Object.prototype.hasOwnProperty.call(context, key)) {
        return context[key];
      }
      unresolved = true;
      return match;
    });
    if (next === current) {
      return unresolved || /\$\{/.test(next) ? null : next.trim();
    }
    current = next;
  }
  return /\$\{/.test(current) ? null : current.trim();
}

function buildContext(chain, { ownOnly }) {
  const context = {};
  const sources = ownOnly ? [chain[0]] : [...chain].reverse();
  for (const entry of sources) {
    for (const [key, value] of Object.entries(entry.pom.properties || {})) {
      context[key] = value;
    }
  }
  const pom = chain[0].pom;
  const ownVersion = pom.version || null;
  const effectiveVersion = ownVersion || pom.parent?.version || null;
  const groupId = pom.groupId || pom.parent?.groupId || null;
  context["project.version"] = effectiveVersion;
  context["pom.version"] = effectiveVersion;
  context["version"] = effectiveVersion;
  context["project.groupId"] = groupId;
  context["pom.groupId"] = groupId;
  context["project.artifactId"] = pom.artifactId;
  context["pom.artifactId"] = pom.artifactId;
  context["project.parent.version"] = pom.parent?.version || null;
  context["project.parent.groupId"] = pom.parent?.groupId || null;
  context["project.parent.artifactId"] = pom.parent?.artifactId || null;
  return context;
}

function isProjectVersionExpression(expression) {
  if (!expression) return false;
  const compact = expression.replace(/\s+/g, "");
  return (
    compact === "${project.version}" ||
    compact === "${pom.version}" ||
    compact === "${version}"
  );
}

function dependencyMatchesInternal(dep, internalGroupId, internalArtifactIds) {
  return (
    dep.groupId === internalGroupId &&
    internalArtifactIds.has(dep.artifactId)
  );
}

/**
 * Internal dependency versions explicitly controlled by the module's own POM
 * (direct declarations, module-level dependencyManagement, or module-level
 * properties). Versions inherited only from a parent POM are deliberately
 * excluded so changing a central parent property does not release consumers.
 */
export function ownInternalDependencyVersions(
  modulePath,
  pomText,
  readPom,
  internalGroupId,
  internalArtifactIds
) {
  const chain = loadPomChain(modulePath, pomText, readPom);
  const pom = chain[0].pom;
  const ownContext = buildContext(chain, { ownOnly: true });
  const versions = {};

  const management = new Map();
  for (const dep of pom.dependencyManagement) {
    if (!dependencyMatchesInternal(dep, internalGroupId, internalArtifactIds)) continue;
    if (!dep.version || isProjectVersionExpression(dep.version)) continue;
    const resolved = resolveValue(dep.version, ownContext);
    if (resolved !== null) {
      management.set(dep.artifactId, {
        groupId: internalGroupId,
        artifactId: dep.artifactId,
        version: resolved,
        source: "dependencyManagement",
      });
    }
  }

  for (const dep of pom.dependencies) {
    if (!dependencyMatchesInternal(dep, internalGroupId, internalArtifactIds)) continue;
    if (dep.version) {
      if (isProjectVersionExpression(dep.version)) continue;
      const resolved = resolveValue(dep.version, ownContext);
      if (resolved !== null) {
        versions[dep.artifactId] = {
          groupId: internalGroupId,
          artifactId: dep.artifactId,
          version: resolved,
          source: "dependency",
        };
      }
      continue;
    }
    if (management.has(dep.artifactId)) {
      versions[dep.artifactId] = management.get(dep.artifactId);
    }
  }

  for (const [artifactId, entry] of management.entries()) {
    if (!versions[artifactId]) versions[artifactId] = entry;
  }
  return versions;
}

/**
 * Full effective internal dependency versions, including parent inheritance.
 * Used for graph validation/inspection; explicit-adoption detection uses
 * ownInternalDependencyVersions instead.
 */
export function effectiveInternalDependencyVersions(
  modulePath,
  pomText,
  readPom,
  internalGroupId,
  internalArtifactIds
) {
  const chain = loadPomChain(modulePath, pomText, readPom);
  const context = buildContext(chain, { ownOnly: false });
  const management = new Map();
  for (const entry of [...chain].reverse()) {
    for (const dep of entry.pom.dependencyManagement) {
      if (!dependencyMatchesInternal(dep, internalGroupId, internalArtifactIds)) continue;
      if (!dep.version) continue;
      const resolved = resolveValue(dep.version, context);
      if (resolved !== null) {
        management.set(dep.artifactId, resolved);
      }
    }
  }
  const versions = {};
  for (const dep of chain[0].pom.dependencies) {
    if (!dependencyMatchesInternal(dep, internalGroupId, internalArtifactIds)) continue;
    const raw = dep.version || management.get(dep.artifactId);
    const resolved = resolveValue(raw, context);
    if (resolved !== null) {
      versions[dep.artifactId] = {
        groupId: internalGroupId,
        artifactId: dep.artifactId,
        version: resolved,
      };
    }
  }
  return versions;
}

export function buildDependencyGraph(modules, internalGroupId, internalArtifactIds) {
  const graph = new Map();
  for (const module of modules) {
    const deps = new Set();
    for (const dep of module.pom.dependencies) {
      if (!dependencyMatchesInternal(dep, internalGroupId, internalArtifactIds)) continue;
      if (dep.artifactId !== module.id) deps.add(dep.artifactId);
    }
    graph.set(module.id, deps);
  }
  return graph;
}

export function topologicalOrder(modules, graph) {
  const remaining = new Map();
  const consumers = new Map();
  for (const module of modules) {
    remaining.set(module.id, graph.get(module.id).size);
    consumers.set(module.id, new Set());
  }
  for (const [consumer, deps] of graph.entries()) {
    for (const dep of deps) {
      if (!consumers.has(dep)) continue;
      consumers.get(dep).add(consumer);
    }
  }

  const ready = [...remaining.entries()]
    .filter(([, count]) => count === 0)
    .map(([id]) => id)
    .sort();
  const orderedIds = [];
  while (ready.length > 0) {
    const id = ready.shift();
    orderedIds.push(id);
    for (const consumer of [...consumers.get(id)].sort()) {
      const next = remaining.get(consumer) - 1;
      remaining.set(consumer, next);
      if (next === 0) {
        ready.push(consumer);
        ready.sort();
      }
    }
  }
  if (orderedIds.length !== modules.length) {
    const cyclic = modules
      .map((module) => module.id)
      .filter((id) => !orderedIds.includes(id));
    throw new Error(`Internal Maven dependency cycle detected: ${cyclic.join(", ")}`);
  }
  const byId = new Map(modules.map((module) => [module.id, module]));
  return orderedIds.map((id) => byId.get(id));
}

export function discoverModules(repoRoot) {
  const rootPomPath = path.join(repoRoot, "pom.xml");
  const rootXml = fs.readFileSync(rootPomPath, "utf8");
  const rootPom = parsePom(rootXml, "pom.xml");
  if (!rootPom.groupId || !rootPom.artifactId || !rootPom.version) {
    throw new Error("Root pom.xml must declare groupId, artifactId, and version");
  }
  if (rootPom.modules.length === 0) {
    throw new Error("Root pom.xml declares no <modules>");
  }

  const internalGroupId = rootPom.groupId;
  const modules = [];
  for (const declaredPath of rootPom.modules) {
    const modulePath = normalizeModulePath(declaredPath);
    const pomRelativePath = `${modulePath}/pom.xml`;
    const absolute = path.join(repoRoot, ...pomRelativePath.split("/"));
    if (!fs.existsSync(absolute)) {
      throw new Error(`Declared module POM does not exist: ${pomRelativePath}`);
    }
    const xml = fs.readFileSync(absolute, "utf8");
    const pom = parsePom(xml, pomRelativePath);
    if (!pom.artifactId) {
      throw new Error(`Module POM is missing artifactId: ${pomRelativePath}`);
    }
    if (!pom.version) {
      throw new Error(
        `Module POM must declare its own <version> (not inherit it): ${pomRelativePath}`
      );
    }
    if (!isValidVersion(pom.version) || /-SNAPSHOT$/i.test(pom.version)) {
      throw new Error(
        `Module POM must declare a permanent release version: ${pomRelativePath} has ${pom.version}`
      );
    }
    modules.push({
      id: pom.artifactId,
      artifactId: pom.artifactId,
      path: modulePath,
      pomPath: pomRelativePath,
      xml,
      pom,
    });
  }

  const ids = new Set();
  for (const module of modules) {
    if (ids.has(module.id)) {
      throw new Error(`Duplicate Maven module artifactId: ${module.id}`);
    }
    ids.add(module.id);
  }

  const graph = buildDependencyGraph(modules, internalGroupId, ids);
  const ordered = topologicalOrder(modules, graph);
  return {
    root: {
      path: "pom.xml",
      xml: rootXml,
      pom: rootPom,
      id: "root-parent",
      artifactId: rootPom.artifactId,
      groupId: rootPom.groupId,
      version: rootPom.version,
    },
    internalGroupId,
    internalArtifactIds: ids,
    modules: ordered,
    graph,
  };
}
