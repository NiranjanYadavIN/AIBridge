export class BridgeError extends Error {
  constructor(code, message) { super(message); this.code = code; }
}
export const LIMITS = Object.freeze({maxBody:262144, maxToolInput:16384, maxText:4000, maxOutput:16384, maxPages:3, timeoutMs:10000, userReads:50, globalReads:500, maxInvites:15});
export const FIELDS = ["title","headings","text","links"];
export function exactHttps(raw) {
  if (typeof raw !== "string" || raw.length > 1024 || !raw.startsWith("https://") || /[\s\\]/u.test(raw)) throw new BridgeError("UNSAFE_TARGET","Expected an exact HTTPS URL.");
  let u; try { u=new URL(raw); } catch { throw new BridgeError("UNSAFE_TARGET","Invalid URL."); }
  if (u.protocol!=="https:" || u.username || u.password || u.port || u.search || u.hash ||
      !/^(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z](?:[a-z0-9-]*[a-z0-9])?$/i.test(u.hostname) ||
      /(?:^|\.)(?:localhost|local|internal|invalid|test|example|onion)$/i.test(u.hostname) ||
      /%(?:00|2e|2f|5c)/i.test(u.pathname) || u.href!==raw) throw new BridgeError("UNSAFE_TARGET","Only canonical approved HTTPS pages are accepted.");
  return u.href;
}
export function registry(raw) {
  let list; try { list=JSON.parse(raw??"[]"); } catch { throw new BridgeError("CONFIG_ERROR","Source registry invalid."); }
  if (!Array.isArray(list)||list.length>100) throw new BridgeError("CONFIG_ERROR","Source registry invalid.");
  const map=new Map();
  for(const row of list) {
    if (!row || typeof row.authorization!=="string" || !row.authorization.trim() || row.authorization.length>300 || row.ownerControlled!==true) throw new BridgeError("CONFIG_ERROR","Owner-controlled source and authorization evidence required.");
    const url=exactHttps(row.url);
    if(map.has(url)) throw new BridgeError("CONFIG_ERROR","Duplicate source.");
    const profiles=row.profiles??[];
    if(!Array.isArray(profiles)||profiles.length>1||profiles.some(p=>p!=="product_jsonld"))throw new BridgeError("CONFIG_ERROR","Invalid source extraction profiles.");
    map.set(url,{url,profiles});
  }
  return map;
}
export function authorizePages(urls, sources) {
  if (!Array.isArray(urls)||urls.length<1||urls.length>LIMITS.maxPages||new Set(urls).size!==urls.length) throw new BridgeError("INVALID_REQUEST","Choose one to three distinct pages.");
  return urls.map(raw=>{const url=exactHttps(raw);if(!sources.has(url))throw new BridgeError("UNAUTHORIZED_SOURCE","Page is not in the authorized source registry.");return url;});
}
export function safeError(e) {
  return e instanceof BridgeError ? {code:e.code,message:e.message} : {code:"INTERNAL_ERROR",message:"Execution failed; no result confirmed."};
}
