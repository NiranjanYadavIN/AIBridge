import {readFile} from "node:fs/promises";
import {pathToFileURL} from "node:url";
import {authConfig} from "./auth.mjs";
import {registry} from "./policy.mjs";

export function inspectConfig(config){
 const errors=[],v=config?.vars??{};
 const require=(condition,message)=>{if(!condition)errors.push(message);};
 require(config?.main==="src/index.mjs","Production entry must be src/index.mjs.");
 require(config?.preview_urls===false,"Preview URLs must remain disabled.");
 require(config?.workers_dev===false,"Default deployment must not publish a workers.dev route.");
 require(!config?.routes?.length&&!config?.route,"Default config must not attach a live route.");
 for(const key of ["EXECUTION_ENABLED","BROWSER_VERIFIED","ACCOUNT_ENABLED","ADMIN_ENABLED"])
  require(v[key]==="false",key+" must be false in the checked-in production config.");
 require(v.LOCAL_BILLING_TEST===undefined,"Local billing flag must never be in production.");
 require(config?.browser===undefined,"Browser binding requires separate live-provider verification.");
 require(config?.durable_objects?.bindings?.length===1&&config.durable_objects.bindings[0].name==="QUOTA"&&config.durable_objects.bindings[0].class_name==="QuotaLedger","Only the authoritative quota binding is allowed.");
 require(config?.migrations?.every(m=>!JSON.stringify(m).includes("BillingSandboxObject"))===true,"Sandbox billing migration is not allowed.");
 for(const key of Object.keys(v))require(!/(SECRET|COOKIE_KEY|ADMIN_TOKEN|API_KEY|PASSWORD)/i.test(key),"Secret variable must not be committed: "+key);
 require(v.APPROVED_SOURCES_JSON==="[]","Checked-in source registry must be empty.");
 require(v.INVITED_SUBJECTS_JSON==="[]","Checked-in invitations must be empty.");
 require(!v.ISSUER&&!v.JWKS_URL&&!v.RESOURCE_URL&&!v.AUDIENCE,"Provider and live route settings belong to owner-approved deployment configuration.");
 return {ok:errors.length===0,errors};
}
// Configuration-only check for a proposed private read-only pilot. Never deploys or contacts a provider.
export function inspectPilotEnv(env){
 const errors=[];
 try{authConfig(env);}catch{errors.push("MCP authentication configuration is incomplete or invalid.");}
 try{if(registry(env.APPROVED_SOURCES_JSON).size<1)errors.push("At least one authorized source is required.");}catch{errors.push("Source registry invalid.");}
 if(env.BROWSER_VERIFIED!=="false"||env.BROWSER)errors.push("Browser must remain disabled for the first read-only pilot.");
 if(env.ADMIN_ENABLED!=="false")errors.push("Admin must remain disabled until operator authentication is verified.");
 if(env.LOCAL_BILLING_TEST!==undefined||env.BILLING_SANDBOX)errors.push("Test billing is forbidden in pilot.");
 if(!["true","false"].includes(env.EXECUTION_ENABLED))errors.push("Execution flag must be explicit.");
 return {ok:errors.length===0,errors,liveVerificationRequired:true};
}
if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href){
 const c=JSON.parse(await readFile(new URL("../wrangler.jsonc",import.meta.url),"utf8"));
 const report=inspectConfig(c);
 if(!report.ok){console.error(report.errors.join("\n"));process.exitCode=1;}
 else console.log("PASS: checked-in production configuration is inert; no sandbox, secrets, public route or browser binding.");
}
