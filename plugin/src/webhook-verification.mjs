// Provider-neutral raw-body HMAC verification primitive for an eventual gateway adapter.
// This does not fetch payment status, accept payments, or prove a capture by itself.
export async function verifyWebhookHmac(rawBytes,hexSignature,secret){
 if(!(rawBytes instanceof Uint8Array)||rawBytes.length>65536||typeof hexSignature!=="string"||!/^[0-9a-f]{64}$/i.test(hexSignature)||typeof secret!=="string"||secret.length<16)return false;
 const signature=Uint8Array.from(hexSignature.match(/../g),x=>parseInt(x,16));
 const key=await crypto.subtle.importKey("raw",new TextEncoder().encode(secret),{name:"HMAC",hash:"SHA-256"},false,["verify"]);
 return crypto.subtle.verify("HMAC",key,signature,rawBytes);
}
