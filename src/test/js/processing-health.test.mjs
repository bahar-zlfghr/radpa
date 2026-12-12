import test from "node:test";
import assert from "node:assert/strict";
import {createProcessingHealth,renderProcessingHealth} from "../../main/resources/static/processing-health.mjs";
const helpers={esc:value=>String(value).replaceAll("<","&lt;"),fa:String};
const snapshot={intakeEnabled:true,webhookEnabled:false,automationState:"READY",checkpoints:[],backlog:{eventsWaiting:2,handoversWaiting:1,handoversProcessing:0,unconfirmedWrites:3,pendingTransitions:1}};
test("processing health reveals unavailable status without retaining stale success",async()=>{
    let fail=false;const health=createProcessingHealth({identity:()=>({permissions:["PROCESSING_READ"]}),api:async()=>{if(fail)throw Error("secret");return snapshot;},onChange:()=>{}});
    await health.refresh(true);assert.match(health.markup(helpers),/ارسال‌های تأییدنشده/);
    fail=true;await health.refresh(true);assert.match(health.markup(helpers),/وضعیت قبلی قابل اتکا نیست/);assert.ok(!health.markup(helpers).includes("secret"));
});
test("processing health never calls protected endpoint without permission",async()=>{
    const health=createProcessingHealth({identity:()=>({permissions:["JIRA_READ"]}),api:()=>{throw Error("must not call");},onChange:()=>{}});
    await health.refresh();assert.equal(health.markup(helpers),"");
});
test("processing health deduplicates requests and throttles completed checks",async()=>{
    let calls=0,resolve,now=0;const health=createProcessingHealth({identity:()=>({permissions:["PROCESSING_READ"]}),api:()=>{calls++;return new Promise(done=>{resolve=done;});},clock:()=>now,onChange:()=>{}});
    const first=health.refresh();const second=health.refresh();assert.equal(calls,1);resolve(snapshot);await Promise.all([first,second]);await health.refresh();assert.equal(calls,1);
    now=31000;const next=health.refresh();assert.equal(calls,2);resolve(snapshot);await next;
    assert.ok(!renderProcessingHealth({...snapshot,automationState:"<script>"},helpers).includes("<script>"));
});
