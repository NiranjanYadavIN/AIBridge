import test from "node:test";
import assert from "node:assert/strict";
import {generateKeyPair,SignJWT} from "jose";
import {verifyInvitedToken,authConfig} from "../src/auth.mjs";
import {handleRequest} from "../src/index.mjs";
import {reserveReads,quotaStatus} from "../src/ledger.mjs";
import {handleMcp,createServer} from "../src/mcp.mjs";
import {smokeCheck} from "../src/deployment-smoke.mjs";
import {BridgeError} from "../src/policy.mjs";
import {WebStandardStreamableHTTPServerTransport} from "@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js";
const root="https://bridge.owner-domain.com",issuer="https://identity.owner-domain.com",source="https://owner-domain.com/page";
const env={ISSUER:issuer,JWKS_URL:issuer+"/jwks",AUDIENCE:root+"/mcp",RESOURCE_URL:root+"/mcp",REQUIRED_SCOPE:"aibridge:read",INVITED_SUBJECTS_JSON:'["alice","bob"]',APPROVED_SOURCES_JSON:JSON.stringify([{url:source,ownerControlled:true,authorization:"test fixture"}]),EXECUTION_ENABLED:"true",BROWSER_VERIFIED:"false",ADMIN_ENABLED:"false"};
const keys=await generateKeyPair("ES256");
const token=async sub=>new SignJWT({scope:env.REQUIRED_SCOPE}).setProtectedHeader({alg:"ES256"}).setIssuer(issuer).setAudience(env.AUDIENCE).setSubject(sub).setIssuedAt().setExpirationTime("5m").sign(keys.privateKey);
test("production HTTP routing with signed invited tokens and actual MCP SDK transport",async()=>{
 let state,reads=0,admissions=0;
 const auth=async(req,e)=>{try{return await verifyInvitedToken(req.headers.get("authorization")?.replace(/^Bearer /,"")??"",keys.publicKey,authConfig(e));}catch{throw new BridgeError("UNAUTHORIZED","Invalid token");}};
 const meter=async(_env,op,p,count)=>{if(op==="request_admit"){admissions++;return {ok:true};}if(op==="reserve")state=reserveReads(state,p,count,"2026-12-14");return {ok:true,...quotaStatus(state,p,"2026-12-14")};};
 const mcp=async(req,e,p,body)=>{
  const server=createServer(e,p,{meter,read:async u=>{reads++;return {status:"SUCCEEDED",sourceUrl:u,data:{title:"Fixture"}};}});
  const transport=new WebStandardStreamableHTTPServerTransport({sessionIdGenerator:undefined,enableJsonResponse:true});
  await server.connect(transport);try{return await transport.handleRequest(req,{parsedBody:body});}finally{await server.close();}
 };
 const fetcher=async(url,opts)=>handleRequest(new Request(url,opts),env,{auth,admit:meter,mcp});
 const alice=await token("alice"),bob=await token("bob");
 const report=await smokeCheck({base:root,token:alice,source,expectedTitle:"Fixture",mode:"read",fetcher});
 assert.equal(report.ok,true);assert.equal(report.liveReadVerified,true);assert.equal(reads,1);
 const other=await smokeCheck({base:root,token:bob,source,expectedTitle:"Fixture",mode:"read",fetcher});
 assert.equal(other.ok,true);assert.equal(reads,2);
 const before=admissions;
 const denied=await fetcher(root+"/mcp",{method:"POST",headers:{authorization:"Bearer "+await token("uninvited"),"content-type":"application/json"},body:"{}"});
 assert.equal(denied.status,401);assert.equal(admissions,before);
 const cross=await fetcher(root+"/mcp",{method:"POST",headers:{origin:"https://other-domain.com",authorization:"Bearer "+alice},body:"{}"});
 assert.equal(cross.status,403);assert.equal(admissions,before);
});
test("inert deployment probe checks no public execution, no admin, no test billing",async()=>{
 const fetcher=async(url,opts)=>handleRequest(new Request(url,opts),{});
 const report=await smokeCheck({base:root,fetcher});assert.equal(report.ok,true);assert.equal(report.liveReadVerified,false);
 await assert.rejects(smokeCheck({base:"http://owner-domain.com",fetcher}));
});
