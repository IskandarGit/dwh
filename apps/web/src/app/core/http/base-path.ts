/**
 * The folder of the address the program is served from. At the root of an address it is '' and nothing changes.
 * An installation under a folder (https://host/acme/) only rewrites `<base href>` of index.html to "/acme/": the
 * same build then asks for its API, download links and event stream under that folder, and keeps its tab messages
 * and browser storage apart from another installation on the same address.
 */
export function basePath(baseUri: string | null | undefined = documentBaseUri()): string {
  if (!baseUri) return '';
  let path: string;
  try {
    path = new URL(baseUri).pathname;
  } catch {
    return '';
  }
  // A base that is not a path of a site ("about:blank" of a test page) means the root.
  if (!path.startsWith('/')) return '';
  return path.slice(0, path.lastIndexOf('/'));
}

/**
 * A path of this site as the program means it ('/api/v1/…', '/embed/x') turned into the one the browser must ask
 * for. Full addresses and relative paths are returned as they are.
 */
export function underBasePath(url: string, base: string = basePath()): string {
  if (!base || !url.startsWith('/') || url.startsWith('//')) return url;
  return base + url;
}

/** The reverse of {@link underBasePath}, for code that reads a path the browser reports. */
export function withoutBasePath(path: string, base: string = basePath()): string {
  if (!base) return path;
  if (path === base) return '/';
  return path.startsWith(`${base}/`) ? path.slice(base.length) : path;
}

/**
 * The name of a browser storage key or a tab channel of this installation. Storage and channels belong to the
 * whole address, so two installations on one address would otherwise sign each other out and share settings.
 */
export function scopedName(name: string, base: string = basePath()): string {
  return base ? `${name}:${base}` : name;
}

function documentBaseUri(): string | null {
  return typeof document === 'undefined' ? null : document.baseURI;
}
