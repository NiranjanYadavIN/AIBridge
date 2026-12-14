import test from "node:test";
import assert from "node:assert/strict";
import {accountTransition} from "../src/sessions.mjs";
const p="a".repeat(64),q="b".repeat(64),x="X".repeat(43),y="Y".repeat(43),t=1000000;
test("one-use login states, bounded lifetime and expiry",()=>{
 const s=accountTransition(undefined,"account_consume_state",{stateId:x,exp:t+300000},t).state;
 assert.throws(()=>accountTransition(s,"account_consume_state",{stateId:x,exp:t+300000},t),/already consumed/);
 assert.throws(()=>accountTransition(s,"account_consume_state",{stateId:y,exp:t+300001},t));
 assert.equal(accountTransition(s,"account_consume_state",{stateId:y,exp:t+600000},t+300000).valid,true);
});
test("session rotation, isolation, stale logout and revocation",()=>{
 let s=accountTransition(undefined,"account_create_session",{principal:p,sessionId:x,exp:t+900000},t).state;
 s=accountTransition(s,"account_create_session",{principal:p,sessionId:y,exp:t+900000},t).state;
 assert.equal(accountTransition(s,"account_check_session",{principal:p,sessionId:x},t).valid,false);
 assert.equal(accountTransition(s,"account_check_session",{principal:q,sessionId:y},t).valid,false);
 s=accountTransition(s,"account_revoke_session",{principal:p,sessionId:x},t).state;
 assert.equal(accountTransition(s,"account_check_session",{principal:p,sessionId:y},t).valid,true);
 s=accountTransition(s,"account_revoke_session",{principal:p,sessionId:y},t).state;
 assert.equal(accountTransition(s,"account_check_session",{principal:p,sessionId:y},t).valid,false);
});
