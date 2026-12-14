import test from "node:test";
import assert from "node:assert/strict";
import {productRecords} from "../src/records.mjs";
import {createServer} from "../src/mcp.mjs";
import {Client} from "@modelcontextprotocol/sdk/client/index.js";
import {InMemoryTransport} from "@modelcontextprotocol/sdk/inMemory.js";
const url="https://owner-domain.com/catalog",p="a".repeat(64);
test("JSON-LD product profile preserves names, prices and missing fields; blocks foreign links",()=>{
 const a={"@type":"Product",name:" Widget ",sku:"W1",url:"/widget",offers:{price:"12.50",priceCurrency:"USD"}};
 const b={"@type":["Thing","Product"],name:"Other",url:"https://foreign-domain.com/item",offers:{price:"not a price",priceCurrency:"BAD!"}};
 const result=productRecords([{"@graph":[a,a,b,{"@type":"Person",name:"Ignore"}]}],url,20);
 assert.deepEqual(result.records,[{name:"Widget",sku:"W1",url:"https://owner-domain.com/widget",price:"12.50",currency:"USD"},{name:"Other",sku:null,url:null,price:null,currency:null}]);
 assert.equal(productRecords([[a,b]],url,1).truncated,true);
 assert.throws(()=>productRecords([a],url,21));
});
test("MCP record calls require approved profile and reserve before reads",async()=>{
 let events=[];
 const server=createServer({EXECUTION_ENABLED:"true",APPROVED_SOURCES_JSON:JSON.stringify([{url,ownerControlled:true,authorization:"fixture",profiles:["product_jsonld"]},{url:"https://owner-domain.com/other",ownerControlled:true,authorization:"fixture"}])},p,{meter:async()=>{events.push("reserve");},records:async(u,profile,limit)=>{events.push("extract");assert.equal(u,url);assert.equal(profile,"product_jsonld");assert.equal(limit,2);return {status:"SUCCEEDED",data:{records:[{name:"Widget"}]}};}});
 const client=new Client({name:"test",version:"1"});const [ct,st]=InMemoryTransport.createLinkedPair();await server.connect(st);await client.connect(ct);
 try{
  const denied=await client.callTool({name:"extract_records",arguments:{url:"https://owner-domain.com/other",profile:"product_jsonld",limit:2}});assert.equal(denied.isError,true);assert.deepEqual(events,[]);
  const ok=await client.callTool({name:"extract_records",arguments:{url,profile:"product_jsonld",limit:2}});assert.equal(ok.isError,false);assert.deepEqual(events,["reserve","extract"]);
 }finally{await client.close();await server.close();}
});
