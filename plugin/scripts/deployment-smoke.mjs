import {smokeCheck} from "../src/deployment-smoke.mjs";
try{
 const report=await smokeCheck({base:process.env.AIBRIDGE_BASE,token:process.env.AIBRIDGE_SMOKE_TOKEN,source:process.env.AIBRIDGE_FIXTURE_URL,expectedTitle:process.env.AIBRIDGE_FIXTURE_TITLE,mode:process.env.AIBRIDGE_SMOKE_MODE??"inert"});
 console.log(JSON.stringify(report,null,2));
}catch(e){console.error("Deployment smoke failed:",e.message);process.exitCode=1;}
