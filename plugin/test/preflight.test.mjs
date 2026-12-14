import test from "node:test";
import assert from "node:assert/strict";
import {readFile} from "node:fs/promises";
import {inspectConfig,inspectPilotEnv} from "../src/preflight.mjs";
const cfg=JSON.parse(await readFile(new URL("../wrangler.jsonc",import.meta.url),"utf8"));
test("production is inert and rejects accidental activation or test config",()=>{
 assert.equal(inspectConfig(cfg).ok,true);
 for(const key of ["EXECUTION_ENABLED","BROWSER_VERIFIED","ACCOUNT_ENABLED","ADMIN_ENABLED"]){const c=structuredClone(cfg);c.vars[key]="true";assert.equal(inspectConfig(c).ok,false);}
 const c=structuredClone(cfg);c.vars.LOCAL_BILLING_TEST="true";assert.equal(inspectConfig(c).ok,false);
 const secret=structuredClone(cfg);secret.vars.OIDC_CLIENT_SECRET="fixture";assert.equal(inspectConfig(secret).ok,false);
 assert.equal(inspectConfig({...cfg,workers_dev:true}).ok,false);
 assert.equal(inspectConfig({...cfg,browser:{binding:"BROWSER"}}).ok,false);
});
test("pilot preflight does not claim live verification",()=>{
 const env={ISSUER:"https://id.owner-domain.com",JWKS_URL:"https://id.owner-domain.com/jwks",AUDIENCE:"https://bridge.owner-domain.com/mcp",RESOURCE_URL:"https://bridge.owner-domain.com/mcp",REQUIRED_SCOPE:"aibridge:read",INVITED_SUBJECTS_JSON:'["a","b"]',APPROVED_SOURCES_JSON:JSON.stringify([{url:"https://owner-domain.com/page",ownerControlled:true,authorization:"fixture only"}]),BROWSER_VERIFIED:"false",ADMIN_ENABLED:"false",EXECUTION_ENABLED:"false"};
 assert.deepEqual(inspectPilotEnv(env),{ok:true,errors:[],liveVerificationRequired:true});
 assert.equal(inspectPilotEnv({...env,BROWSER_VERIFIED:"true"}).ok,false);
 assert.equal(inspectPilotEnv({...env,ISSUER:""}).ok,false);
 assert.equal(inspectPilotEnv({...env,APPROVED_SOURCES_JSON:"[]"}).ok,false);
});
