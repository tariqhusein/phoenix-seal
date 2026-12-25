const VERSION_RE =
  /^(?:\d+\.\d+\.\d+)(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$/;

export function isValidVersion(version) {
  return typeof version === "string" && VERSION_RE.test(version);
}

export function parseVersion(version) {
  if (!isValidVersion(version)) {
    throw new Error(`Invalid semantic version: ${version}`);
  }
  const normalized = version.replace(/^v/, "").split("+")[0];
  const [core, prerelease] = normalized.split("-", 2);
  const [major, minor, patch] = core.split(".").map((part) => Number(part));
  return {
    major,
    minor,
    patch,
    prerelease: prerelease || null,
  };
}

export function compareVersions(left, right) {
  const a = parseVersion(left);
  const b = parseVersion(right);
  for (const key of ["major", "minor", "patch"]) {
    if (a[key] !== b[key]) return a[key] < b[key] ? -1 : 1;
  }
  if (a.prerelease === b.prerelease) return 0;
  if (a.prerelease === null) return 1;
  if (b.prerelease === null) return -1;
  return a.prerelease < b.prerelease ? -1 : 1;
}

export function bumpVersion(version, releaseType) {
  const { major, minor, patch } = parseVersion(version);
  switch (releaseType) {
    case "major":
      return `${major + 1}.0.0`;
    case "minor":
      return `${major}.${minor + 1}.0`;
    case "patch":
      return `${major}.${minor}.${patch + 1}`;
    default:
      throw new Error(`Unsupported release type: ${releaseType}`);
  }
}

export function pickHighestVersion(versions) {
  return [...versions].sort(compareVersions).at(-1) || null;
}
