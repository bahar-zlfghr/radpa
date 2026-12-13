import test from "node:test";
import assert from "node:assert/strict";
import {selectedEvidence,renderRecurringEvidence} from "../../main/resources/static/jira-assistance-evidence.mjs";

test("selected witness preserves whitespace and Persian half spaces exactly",()=>{
    const quote="  شاهد آموزشی با نیم‌فاصله و متن اصلی  ";
    assert.equal(selectedEvidence("prefix"+quote+"suffix",6,6+quote.length),quote);
    assert.throws(()=>selectedEvidence(quote,0,3));
    assert.throws(()=>selectedEvidence("a".repeat(2001),0,2001));
});
test("explanation escapes Jira content and reports stale evidence",()=>{
    const esc=value=>String(value).replaceAll("&","&amp;").replaceAll("<","&lt;").replaceAll(">","&gt;");
    const html=renderRecurringEvidence({sources:[{key:"BUG-1",title:"<script>alert(1)</script>",project:"BUG",product:"A",customers:"B"}],commonWords:["<img>"],minimumSimilarity:0.7,threshold:0.65,minimumOccurrences:3,windowDays:30,unavailableSources:1,eligible:false},esc);
    assert.ok(!html.includes("<script>"));
    assert.ok(!html.includes("<img>"));
    assert.ok(html.includes("&lt;script&gt;"));
    assert.ok(html.includes("جست‌وجو را دوباره اجرا کنید"));
    assert.ok(html.includes("منابع خارج از نتیجه"));
});

test("single accessible source does not claim a pairwise score",()=>{
    const html=renderRecurringEvidence({sources:[{key:"BUG-1",title:"عنوان",project:"BUG",product:"A",customers:"B"}],commonWords:[],minimumSimilarity:0,threshold:.65,minimumOccurrences:3,windowDays:30,unavailableSources:2,eligible:false},String);
    assert.ok(html.includes("قابل محاسبه نیست"));
});
