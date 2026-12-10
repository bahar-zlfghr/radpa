import test from "node:test";
import assert from "node:assert/strict";
import {closureFormMarkup,checkClosureNotice} from "../../main/resources/static/jira-closure.mjs";
const esc=value=>String(value??"").replaceAll("&","&amp;").replaceAll("<","&lt;").replaceAll(">","&gt;").replaceAll('"',"&quot;");
const review={state:"DRAFT",templateVersion:1,cycle:1,items:[{id:"result",label:"نتیجه بررسی شد",required:true}],
    answers:{checks:{result:true},problemSummary:"</textarea><script>alert(1)</script>",cause:"",solution:"اقدام انجام شد"}};
test("closure draft escapes source text and does not demand an invented cause",()=>{
    const html=closureFormMarkup(review,esc);
    assert.ok(!html.includes("<script>"));
    assert.ok(html.includes("&lt;script&gt;"));
    assert.match(html,/name="cause" maxlength="3000"/);
    assert.ok(!html.match(/name="cause"[^>]*required/));
    assert.match(html,/name="check:result" checked required/);
    assert.ok(html.includes("data-closure-draft"));
});
test("submitted and reopened closure records preserve answers without exposing draft editing",()=>{
    for(const state of ["SUBMITTED","PUBLISHING","PUBLISHED","REOPENED"]){
        const html=closureFormMarkup({...review,state},esc);
        assert.ok(html.includes("<fieldset disabled>"));
        assert.ok(!html.includes("data-closure-draft"));
        assert.ok(html.includes("اقدام انجام شد"));
    }
});

test("a delayed closure notice never replaces a form the analyst opened meanwhile",async()=>{
    const before=globalThis.document;let modalOpen=false,shown=0,finish;
    globalThis.document={querySelector:selector=>selector==="#modal"?{get open(){return modalOpen;}}:null};
    try{
        const pending=checkClosureNotice({username:"analyst",api:()=>new Promise(resolve=>{finish=resolve;}),modal:()=>{shown++;}});
        modalOpen=true;
        finish([{id:"new-closure",owner:"analyst",state:"PENDING"}]);
        await pending;assert.equal(shown,0);
    }finally{globalThis.document=before;}
});

test("closure history navigation requests the next page without losing the previous-page action",async()=>{
    const {openJiraClosures}=await import("../../main/resources/static/jira-closure.mjs");
    const before=globalThis.document,requests=[],rendered=[];
    const next={},previous={},submit={};
    globalThis.document={
        querySelector:selector=>selector.includes("[type=submit]")?submit:
            selector==="[data-closure-next]"?next:selector==="[data-closure-prev]"?previous:null,
        querySelectorAll:()=>[]
    };
    const helpers={username:"analyst",esc,toast:()=>{},modal:(_title,html)=>rendered.push(html),
        api:async(_method,path)=>{requests.push(path);return path.endsWith("=0")?
            Array.from({length:100},(_,i)=>({...review,id:"r"+i,owner:"analyst",issueKey:"SUP-"+i})):[];}};
    try{
        await openJiraClosures(helpers);
        assert.match(rendered[0],/data-closure-next/);
        await next.onclick();
        assert.deepEqual(requests,["/jira-closure?offset=0","/jira-closure?offset=100"]);
        assert.match(rendered[1],/data-closure-prev/);
        await previous.onclick();
        assert.equal(requests[2],"/jira-closure?offset=0");
    }finally{globalThis.document=before;}
});

test("closure notices rotate pending pages so a large backlog does not hide later drafts",async()=>{
    const before=globalThis.document,clock=Date.now,paths=[],shown=[];
    let now=clock()+100000;
    const submit={};
    Date.now=()=>now;
    globalThis.document={querySelector:selector=>selector==="#modal"?{open:false}:
        selector.includes("[type=submit]")?submit:null};
    const entry=id=>({...review,id,owner:"analyst",issueKey:"SUP-1"});
    const helpers={username:"analyst",esc,toast:()=>{},modal:title=>shown.push(title),
        api:async(_method,path)=>{paths.push(path);return paths.length===1?
            Array.from({length:100},(_,i)=>entry("pending-"+i)):[entry("later-draft")];}};
    try{
        await checkClosureNotice(helpers);now+=16000;await checkClosureNotice(helpers);
        assert.deepEqual(paths,["/jira-closure/pending?offset=0","/jira-closure/pending?offset=100"]);
        assert.equal(shown.length,2);
    }finally{Date.now=clock;globalThis.document=before;}
});
