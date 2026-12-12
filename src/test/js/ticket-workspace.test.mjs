import {strict as assert} from "node:assert";
import {test} from "node:test";
import {createTicketWorkspace} from "../../main/resources/static/ticket-workspace.mjs";
import {createJiraMessageForms} from "../../main/resources/static/jira-message-forms.mjs";

function fixture(overrides={}) {
    const pending=new Set(),reviewRuns=new Map(),customerMessages=new Map(),notices=[],updates=[];
    const deps={pending,reviewRuns,customerMessages,api:async()=>({}),accept:()=>{},getState:()=>({tickets:[]}),identity:()=>({username:"analyst"}),
        read:()=>({view:"inbox",selected:"ticket"}),update:value=>updates.push(value),render:()=>{},$:selector=>selector==="#modal"?{open:false}:null,
        toast:(...args)=>notices.push(args),message:String,reviewMessage:String,modal:()=>{},field:()=>"",esc:String,go:async()=>{},navigate:()=>{},...overrides};
    return {feature:createTicketWorkspace(deps),deps,notices,updates};
}
const ticket={id:"ticket",key:"TEST-1",version:7};

test("ticket commands prevent concurrent duplicate writes and release the guard after failure",async()=>{
    let reject,calls=0;
    const {feature,deps}=fixture({api:()=>{calls++;return new Promise((resolve,fail)=>{reject=fail;});}});
    const first=feature.command(ticket,"start");
    assert.equal(await feature.command(ticket,"start"),"in-progress");
    assert.equal(calls,1);
    reject(Error("failed"));await assert.rejects(first,/failed/);
    assert.equal(deps.pending.has(ticket.id),false);
});

test("Jira review applies the returned state and receipts once and preserves ticket version",async()=>{
    const calls=[],accepted=[];
    const customer={status:"COMPLETE",token:"receipt"};
    const state={tickets:[]};
    const {feature,deps}=fixture({api:async(...args)=>{
        calls.push(args);return args[1]==="/jira-review/session"?{configured:true,connected:true}:{state,published:true,customerMessage:customer};
    },accept:value=>accepted.push(value)});
    assert.equal(await feature.command({...ticket,jira:true},"analyze"),"jira-review");
    assert.deepEqual(calls[1],["POST","/tickets/ticket/jira-review",{version:7}]);
    assert.deepEqual(accepted,[state]);
    assert.equal(deps.customerMessages.get("ticket"),customer);
    assert.equal(deps.reviewRuns.get("ticket").published,true);
    assert.equal(deps.pending.size,0);
});

test("a resumed review fails closed instead of silently running the demo analysis",async()=>{
    let calls=0;
    const {feature,deps}=fixture({api:async()=>{calls++;return {configured:false};}});
    await assert.rejects(feature.command({...ticket,jira:true},"analyze",{},{resumeReview:true}),/unavailable/);
    assert.equal(calls,1);
    assert.equal(deps.pending.size,0);
});

test("an in-progress analysis does not show success or change the selected tab",async()=>{
    const {feature,deps,notices,updates}=fixture();deps.pending.add("ticket");
    await feature.analyzeTicket(ticket);
    assert.deepEqual(notices,[]);assert.deepEqual(updates,[]);
});

test("resolution dialog applies selection at submit time and preserves versioned command data",async()=>{
    let submit,selected="ticket";const writes=[],updates=[];
    const {feature}=fixture({modal:(title,body,callback)=>{submit=callback;},read:()=>({view:"inbox",selected}),
        api:async(...args)=>{writes.push(args);return {};},update:value=>updates.push(value)});
    feature.resolveModal(ticket);selected="another";
    const values={cause:"recorded cause",solution:"recorded outcome",requirements:["userId"]};
    await submit({get:key=>values[key],getAll:key=>values[key]??[],has:()=>false});
    assert.equal(writes[0][1],"/tickets/ticket/resolve");assert.equal(writes[0][2].version,7);
    assert.deepEqual(writes[0][2].requirements,["userId"]);assert.deepEqual(updates,[]);
});

function formEvent(attributes={}) {
    const button={disabled:false};let prevented=false;
    const target={id:"",dataset:{ticketId:"ticket",token:"receipt"},isConnected:true,
        matches:selector=>selector===".jira-customer-message-form, #jira-message-settings-form",querySelector:()=>button,
        hasAttribute:name=>Boolean(attributes[name])};
    return {target,button,event:{target,preventDefault:()=>{prevented=true;}},prevented:()=>prevented};
}

test("customer message reconciliation sends only the comment reference and recovers after failure",async()=>{
    const input=formEvent({"data-reconcile":true});const calls=[],notices=[];
    const feature=createJiraMessageForms({api:async(...args)=>{calls.push(args);throw Error("unconfirmed");},readForm:()=>({get:key=>key==="commentId"?"comment-1":"draft"}),
        jiraCustomerMessages:new Map(),toast:(...args)=>notices.push(args)});
    assert.equal(await feature.handleSubmit(input.event),true);
    assert.equal(input.prevented(),true);assert.equal(input.button.disabled,false);
    assert.deepEqual(calls,[['POST','/tickets/ticket/jira-review/customer-message/reconcile',{commentId:"comment-1",abandon:false}]]);
    assert.deepEqual(notices,[["unconfirmed","error"]]);
});

test("customer forms ignore duplicate submissions and stale draft tokens",async()=>{
    const input=formEvent();input.button.disabled=true;
    const messages=new Map([["ticket",{token:"new",body:"current"}]]);
    const feature=createJiraMessageForms({api:()=>{throw Error("must not run");},jiraCustomerMessages:messages});
    assert.equal(await feature.handleSubmit(input.event),true);
    feature.handleInput({target:{name:"body",value:"stale",closest:()=>({dataset:{ticketId:"ticket",token:"old"}})}});
    assert.equal(messages.get("ticket").body,"current");
    feature.handleInput({target:{name:"body",value:"fresh",closest:()=>({dataset:{ticketId:"ticket",token:"new"}})}});
    assert.equal(messages.get("ticket").body,"fresh");
});
