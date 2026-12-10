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
