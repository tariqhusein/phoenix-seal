import { DOMParser, XMLSerializer } from "@xmldom/xmldom";

const ELEMENT_NODE = 1;

function isElement(node) {
  return node && node.nodeType === ELEMENT_NODE;
}

export function elementName(node) {
  return node.localName || node.nodeName;
}

export function childElements(parent, name) {
  const result = [];
  if (!parent) return result;
  for (let node = parent.firstChild; node; node = node.nextSibling) {
    if (isElement(node) && (!name || elementName(node) === name)) {
      result.push(node);
    }
  }
  return result;
}

export function firstChild(parent, name) {
  return childElements(parent, name)[0] || null;
}

export function elementText(parent, name) {
  const node = firstChild(parent, name);
  return node ? (node.textContent || "").trim() : null;
}

export function parseXml(xmlText, label = "XML document", options = {}) {
  const errors = [];
  const parser = new DOMParser({
    ...options,
    onError: (level, message) => {
      if (level === "error" || level === "fatalError") {
        errors.push(message);
      }
    },
  });
  const document = parser.parseFromString(xmlText, "text/xml");
  if (errors.length > 0 || !document.documentElement) {
    throw new Error(`Invalid ${label}: ${errors.join("; ") || "missing root element"}`);
  }
  return document;
}

export function parsePom(xmlText, label = "pom.xml") {
  const document = parseXml(xmlText, label);
  const project = document.documentElement;
  if (elementName(project) !== "project") {
    throw new Error(`Invalid ${label}: root element must be <project>`);
  }

  const parentNode = firstChild(project, "parent");
  const parent = parentNode
    ? {
        groupId: elementText(parentNode, "groupId"),
        artifactId: elementText(parentNode, "artifactId"),
        version: elementText(parentNode, "version"),
        relativePath:
          firstChild(parentNode, "relativePath") === null
            ? "../pom.xml"
            : (elementText(parentNode, "relativePath") ?? ""),
      }
    : null;

  const propertiesNode = firstChild(project, "properties");
  const properties = {};
  if (propertiesNode) {
    for (const property of childElements(propertiesNode)) {
      properties[elementName(property)] = (property.textContent || "").trim();
    }
  }

  const readDependencies = (container) => {
    const dependenciesNode = container ? firstChild(container, "dependencies") : null;
    if (!dependenciesNode) return [];
    return childElements(dependenciesNode, "dependency").map((node) => ({
      groupId: elementText(node, "groupId"),
      artifactId: elementText(node, "artifactId"),
      version: elementText(node, "version"),
      type: elementText(node, "type"),
      scope: elementText(node, "scope"),
      optional: elementText(node, "optional"),
    }));
  };

  const dependencyManagementNode = firstChild(project, "dependencyManagement");

  return {
    document,
    root: project,
    xmlText,
    modelVersion: elementText(project, "modelVersion"),
    groupId: elementText(project, "groupId"),
    artifactId: elementText(project, "artifactId"),
    version: elementText(project, "version"),
    packaging: elementText(project, "packaging") || "jar",
    name: elementText(project, "name"),
    description: elementText(project, "description"),
    parent,
    properties,
    dependencies: readDependencies(project),
    dependencyManagement: readDependencies(dependencyManagementNode),
    modules: childElements(firstChild(project, "modules"), "module").map((node) =>
      (node.textContent || "").trim()
    ),
  };
}

export function setProjectVersion(xmlText, newVersion, label = "pom.xml") {
  const document = parseXml(xmlText, label, { locator: true });
  const project = document.documentElement;
  if (elementName(project) !== "project") {
    throw new Error(`Cannot update version in ${label}: root element is not <project>`);
  }
  const versionNode = firstChild(project, "version");
  if (!versionNode) {
    throw new Error(
      `Cannot update version in ${label}: module must declare its own direct <version>`
    );
  }

  // Use the parser's locator to edit only the text of the module's direct
  // <version> element; all other XML, formatting, and line endings are preserved.
  if (versionNode.lineNumber && versionNode.columnNumber) {
    const lineStarts = [0];
    for (let index = 0; index < xmlText.length; index += 1) {
      if (xmlText[index] === "\n") lineStarts.push(index + 1);
    }
    let openStart = (lineStarts[versionNode.lineNumber - 1] || 0) + (versionNode.columnNumber - 1);
    while (openStart < xmlText.length && xmlText[openStart] !== "<") openStart += 1;
    const openEnd = xmlText.indexOf(">", openStart);
    if (openEnd !== -1) {
      const openTag = xmlText.slice(openStart, openEnd + 1);
      if (/\/\s*>$/.test(openTag)) {
        const replacement = `${openTag.replace(/\/\s*>$/, "")}>${newVersion}</${versionNode.nodeName}>`;
        return xmlText.slice(0, openStart) + replacement + xmlText.slice(openEnd + 1);
      }
      const closeStart = xmlText.indexOf(`</${versionNode.nodeName}`, openEnd + 1);
      if (closeStart !== -1) {
        return (
          xmlText.slice(0, openEnd + 1) +
          newVersion +
          xmlText.slice(closeStart)
        );
      }
    }
  }

  // Fallback: DOM mutation + serialization.
  const ownedDocument = versionNode.ownerDocument;
  while (versionNode.firstChild) {
    versionNode.removeChild(versionNode.firstChild);
  }
  versionNode.appendChild(ownedDocument.createTextNode(newVersion));
  return new XMLSerializer().serializeToString(document);
}

/**
 * Update dependency version declarations within a POM XML text.
 *
 * For each `<dependency>` element whose `<artifactId>` matches a key in
 * `depUpdates`, its `<version>` child text is replaced with the corresponding
 * value.  Other XML (parent, properties, other dependencies, formatting) is
 * preserved as much as possible via DOM manipulation and re-serialization.
 *
 * @param xmlText - The original pom.xml content as a string.
 * @param depUpdates - A Map of `artifactId → newVersion` to apply.
 * @returns The updated pom.xml content as a string.
 */
export function updateDependencyVersions(xmlText, depUpdates) {
  if (!depUpdates || depUpdates.size === 0) return xmlText;
  const document = parseXml(xmlText, "text/xml");
  const project = document.documentElement;

  // Helper: update version child of a dependency node.
  function updateDependencyNodeVersion(node, newVersion) {
    const versionNode = firstChild(node, "version");
    if (versionNode) {
      // Preserve existing formatting: replace text content of the version node.
      while (versionNode.firstChild) {
        versionNode.removeChild(versionNode.firstChild);
      }
      versionNode.appendChild(versionNode.ownerDocument.createTextNode(newVersion));
    }
  }

  // Update dependencies section.
  const depsNode = firstChild(project, "dependencies");
  if (depsNode) {
    for (const depNode of childElements(depsNode, "dependency")) {
      const artifactId = elementText(depNode, "artifactId");
      if (artifactId && depUpdates.has(artifactId)) {
        updateDependencyNodeVersion(depNode, depUpdates.get(artifactId));
      }
    }
  }

  // Update dependencyManagement section (versions defined there).
  const depMgmtNode = firstChild(project, "dependencyManagement");
  if (depMgmtNode) {
    for (const depNode of childElements(depMgmtNode, "dependency")) {
      const artifactId = elementText(depNode, "artifactId");
      if (artifactId && depUpdates.has(artifactId)) {
        updateDependencyNodeVersion(depNode, depUpdates.get(artifactId));
      }
    }
  }

  return new XMLSerializer().serializeToString(document);
}

export function getOwnProjectVersion(xmlText, label = "pom.xml") {
  return parsePom(xmlText, label).version;
}
