import { farComputer, stayOnThisComputer } from './far-computer.ts'
import { OWN_CHAT } from './own-window.ts'
import { noteFarTrouble } from './far-trouble.ts'

let apiBase = ''

function detectTauri(): boolean {
  if (typeof window === 'undefined') {
    return false
  }
  return (
    '__TAURI__' in window ||
    '__TAURI_INTERNALS__' in window ||
    window.location?.protocol === 'tauri:'
  )
}

const isTauri = detectTauri()

if (isTauri) {
  // never connects; real port arrives via server-port
  apiBase = 'http://127.0.0.1:0'
}

const initialApiBase = apiBase
/** The main window starts the server and writes its port down here for the chat windows. */
const PORT_KEY = 'bleep.server-port'

// A chat window is for a chat of the computer it was opened on.
if (OWN_CHAT) stayOnThisComputer()

if (isTauri && OWN_CHAT) {
  const follow = () => {
    const port = Number(window.localStorage.getItem(PORT_KEY))
    if (Number.isInteger(port) && port > 0 && port <= 65535) apiBase = `http://127.0.0.1:${port}`
  }
  follow()
  window.addEventListener('storage', (event) => {
    if (event.key === PORT_KEY) follow()
  })
}

const LOOPBACK_BASE_PORT = /^https?:\/\/127\.0\.0\.1:(\d+)$/

export function resetApiBase() {
  apiBase = initialApiBase
}

export function setApiBase(port: number) {
  apiBase = `http://127.0.0.1:${port}`
  if (isTauri && !OWN_CHAT) {
    try {
      window.localStorage.setItem(PORT_KEY, String(port))
    } catch {
      // Only chat windows need it.
    }
  }
}

export function getApiBase(): string {
  return apiBase
}

/** null when no port is known yet (the placeholder base is port 0). */
export function getApiPort(): number | null {
  const match = LOOPBACK_BASE_PORT.exec(apiBase)
  if (!match) {
    return null
  }
  const port = Number(match[1])
  return Number.isInteger(port) && port > 0 && port <= 65535 ? port : null
}

// Who may come in, which computers there are: always about this one, wherever the window works.
const HERE_ONLY = /^\/api\/(?:auth|computers|linked-devices)(?:[/?#]|$)/

export function apiUrl(path: string): string {
  if (path.startsWith('http')) return path
  if (farComputer && /^\/(?:api|v1)\//.test(path) && !HERE_ONLY.test(path)) {
    return `${apiBase}/far/${farComputer.id}${path}`
  }
  return `${apiBase}${path}`
}

/** True when url is served by this Studio backend, so a request to it may carry the sign-in. */
export function isStudioUrl(url: string): boolean {
  const page = typeof window === 'undefined' ? 'http://localhost/' : window.location.href
  try {
    // Resolved, not prefixed: "HTTPS://x" and "//x" are other hosts.
    const studio = new URL(apiBase || page)
    return new URL(url, studio).origin === studio.origin
  } catch {
    return false
  }
}

// Media tools link to the backend origin-relative; Desktop's webview origin is not the backend's.
export function backendPathUrl(url: string): string {
  return /^\/(v1|api)\//.test(url) ? apiUrl(url) : url
}

// Signed backend media (the token is the credential): Desktop's img-src blocks the loopback backend, so fetch it.
export function desktopSignedMediaPath(url: string): string | null {
  return apiBase && /^\/(?:api|v1)\/[^?#]+\/file-signed\?token=[^&#]+$/.test(url) ? url : null
}

// Unsigned links 401: navigation has no Authorization header; leading segments are a proxy
// root_path; isStudioUrl resolves like fetch: backslash, tab or newline spellings are other hosts.
export function protectedBackendPath(url: string): string | null {
  return /^(?:\/[^/?#]+)*?\/(?:v1|api)\/[^?#]+(?:\?[^#]*)?$/.test(url) &&
    !/\/file-signed\?/.test(url) &&
    isStudioUrl(url)
    ? url
    : null
}

// Gallery files and video frames load with the session; an image naming a route that forwards or
// acts on the query (the Hub relay) is never fetched; nested /api or /v1 cannot pass.
export function protectedBackendMediaPath(url: string): string | null {
  const path = protectedBackendPath(url)
  if (path === null) return null
  const at = path.search(/\/(?:api|v1)\//)
  return at >= 0 &&
    /^\/(?:api|v1)\/(?:inference\/)?(?:images|video|audio)\/gallery\/[^/?#]+\/(?:file|frame)(?:\?[^#]*)?$/.test(
      path.slice(at),
    )
    ? path
    : null
}

// Signed gallery media: the URL token is the credential, no session; a plain img may load it.
export function isSignedGalleryMediaUrl(url: string): boolean {
  if (!isStudioUrl(url)) return false
  const page = typeof window === 'undefined' ? 'http://localhost/' : window.location.href
  try {
    const parsed = new URL(url, apiBase || page)
    const at = parsed.pathname.search(/\/(?:api|v1)\//)
    return (
      at >= 0 &&
      /^\/(?:api|v1)\/(?:inference\/)?(?:images|video|audio)\/gallery\/[^/]+\/file-signed$/.test(
        parsed.pathname.slice(at),
      ) &&
      parsed.searchParams.has('token')
    )
  } catch {
    return false
  }
}

/** A URL naming one of this backend's /api or /v1 routes, however it is spelled. */
export function isBackendRouteUrl(url: string): boolean {
  if (!isStudioUrl(url)) return false
  const page = typeof window === 'undefined' ? 'http://localhost/' : window.location.href
  try {
    return /\/(?:api|v1)(?:\/|$)/.test(new URL(url, apiBase || page).pathname)
  } catch {
    return false
  }
}

/**
 * The desktop app, and its server on this very computer: a path from its file windows, its terminal and
 * its folder buttons mean something there. While the window works on another computer they do not.
 */
const isTauriHere = isTauri && farComputer === null

export { isTauri, isTauriHere, noteFarTrouble }
