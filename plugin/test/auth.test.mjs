import test from "node:test";
import assert from "node:assert/strict";
import {generateKeyPair,SignJWT} from "jose";
import {verifyInvitedToken,authenticate,resourceMetadata} from "../src/auth.mjs";
const c={issuer:"https://identity.owner-domain.com",audience:"https://bridge.owner-domain.com/mcp",scope:"aibridge:read",invites:["tester-a","tester-b"]};
const keys=await generateKeyPair("ES256");
const foreign=await generateKeyPair("ES256");
async function signed({sub="tester-a",scope=c.scope,issuer=c.issuer,audience=c.audience,expiry="5m",key=keys.privateKey}={}){
 return new SignJWT({scope}).setProtectedHeader({alg:"ES256"}).setIssuer(issuer).setAudience(audience).setSubject(sub).setIssuedAt().setExpirationTime(expiry).sign(key);
}
test("real signed JWT validation and two distinct invited identities",async()=>{
 const a=await verifyInvitedToken(await signed(),keys.publicKey,c);
 const b=await verifyInvitedToken(await signed({sub:"tester-b"}),keys.publicKey,c);
 assert.match(a,/^[a-f0-9]{64}$/);assert.notEqual(a,b);
 assert.equal(await verifyInvitedToken(await signed(),keys.publicKey,c),a);
});
test("reject expired, uninvited, wrong scope, issuer, audience and signature",async()=>{
 for(const options of [{sub:"stranger"},{scope:"other:read"},{issuer:"https://other-domain.com"},{audience:"https://other-domain.com/mcp"},{expiry:"-5s"},{key:foreign.privateKey}]){
  await assert.rejects(verifyInvitedToken(await signed(options),keys.publicKey,c));
 }
});
test("resource metadata and HTTP resource binding fail closed",async()=>{
 const env={ISSUER:c.issuer,AUDIENCE:c.audience,JWKS_URL:c.issuer+"/jwks",RESOURCE_URL:c.audience,REQUIRED_SCOPE:c.scope,INVITED_SUBJECTS_JSON:JSON.stringify(c.invites)};
 assert.equal(resourceMetadata(env).resource,c.audience);
 assert.throws(()=>resourceMetadata({...env,INVITED_SUBJECTS_JSON:"[]"}));
 await assert.rejects(authenticate(new Request(c.audience),env),/Valid OAuth/);
 await assert.rejects(authenticate(new Request(c.audience+"/other"),env),/Incorrect resource/);
});
