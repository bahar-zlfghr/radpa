import {jiraStatusLabel} from "./jira-status-labels.mjs";
const announced=new Set();
let lastCheck=0;
let pendingOffset=0;

export async function checkClosureNotice(helpers) {
    if(Date.now()-lastCheck<15000 || document.querySelector("#modal")?.open)return;
    lastCheck=Date.now();
    const reviews=await helpers.api("GET","/jira-closure/pending?offset="+pendingOffset);
    // Rotate bounded pages so more than 100 pending forms cannot starve later notices.
    pendingOffset=reviews.length===100?pendingOffset+100:0;
    // A user may open another form while the request is in flight. Never replace that form.
    if(document.querySelector("#modal")?.open)return;
    const next=reviews.find(r=>r.owner===helpers.username && ["PENDING","DRAFT"].includes(r.state) && !announced.has(r.id));
    if(next){announced.add(next.id);await openClosureReview(helpers,next);}
}

export async function openJiraClosures(helpers,offset=0) {
    const {api,esc,modal,toast}=helpers;
    const reviews=await api("GET","/jira-closure?offset="+offset);
    modal("بررسی نتیجهٔ تیکت‌های بسته‌شده",`<div class="jira-editor">
      <p>پاسخ‌ها با ذخیرهٔ پیش‌نویس حفظ می‌شوند. ثبت نهایی، نتیجه را با تأیید شما در کامنت داخلی جیرا منتشر می‌کند.</p>
      <div class="actions">${helpers.canReviewKnowledge?'<button type="button" class="secondary" data-closure-template>تنظیم اقلام چک‌لیست</button>':""}
      ${offset>0?'<button type="button" class="secondary" data-closure-prev>صفحهٔ قبل</button>':""}
      ${reviews.length===100?'<button type="button" class="secondary" data-closure-next>صفحهٔ بعد</button>':""}</div>
      ${reviews.map(r=>`<article class="comment"><h3><bdi>${esc(r.issueKey)}</bdi> · دورهٔ ${r.cycle}</h3>
        <p>مسئول: ${esc(r.owner??"واگذار نشده")} · ${esc(jiraStatusLabel(r.state))}</p>
        ${!r.owner && r.state==="PENDING"?`<button type="button" class="secondary" data-claim-closure="${esc(r.id)}">پذیرش مسئولیت چک‌لیست</button>`:
            r.owner===helpers.username?`<button type="button" class="secondary" data-open-closure="${esc(r.id)}">نمایش نتیجه و چک‌لیست</button>`:""}</article>`).join("") || "<p>چک‌لیست تازه‌ای وجود ندارد.</p>"}</div>`,
        async()=>{});
    document.querySelector("#modal-form [type=submit]").textContent="بستن";
    document.querySelectorAll("[data-open-closure]").forEach(button=>button.onclick=async()=>{
        document.querySelector("#modal").close();await openClosureReview(helpers,reviews.find(r=>r.id===button.dataset.openClosure));
    });
    document.querySelectorAll("[data-claim-closure]").forEach(button=>button.onclick=async()=>{
        button.disabled=true;const review=reviews.find(r=>r.id===button.dataset.claimClosure);
        try{const owned=await api("POST","/jira-closure/"+encodeURIComponent(review.id)+"/claim",{version:review.version});
        document.querySelector("#modal").close();await openClosureReview(helpers,owned);}
        catch(error){toast(error.message,"error");button.disabled=false;}
    });
    for(const [selector,next] of [["[data-closure-prev]",Math.max(0,offset-100)],["[data-closure-next]",offset+100]]) {
        const button=document.querySelector(selector);
        if(button)button.onclick=async()=>{
            button.disabled=true;
            try{await openJiraClosures(helpers,next);}catch(error){toast(error.message,"error");button.disabled=false;}
        };
    }
    const template=document.querySelector("[data-closure-template]");
    if(template)template.onclick=async()=>{
        try{const data=await api("GET","/jira-closure/template");document.querySelector("#modal").close();openTemplate(helpers,data);}
        catch(error){toast(error.message,"error");}
    };
}

export function closureFormMarkup(review,esc) {
    const editable=["PENDING","DRAFT"].includes(review.state),a=review.answers;
    return `<p>نسخهٔ قالب: ${review.templateVersion} · دورهٔ بسته‌شدن: ${review.cycle} · وضعیت: ${esc(jiraStatusLabel(review.state))}</p>
      <fieldset${editable?"":" disabled"}><legend>بررسی‌های نتیجه</legend>
      ${review.items.map(i=>`<label class="check"><input type="checkbox" name="check:${esc(i.id)}"${a.checks?.[i.id]?" checked":""}${i.required?" required":""}>${esc(i.label)}${i.required?" (الزامی)":""}</label>`).join("")}
      <label class="field">شرح مختصر مسئله بدون اطلاعات حساس<textarea name="problemSummary" required minlength="10" maxlength="500" rows="3">${esc(a.problemSummary)}</textarea></label>
      <label class="field">علت ثبت‌شده، در صورت مشخص‌بودن<textarea name="cause" maxlength="3000" rows="3">${esc(a.cause)}</textarea></label>
      <label class="field">اقدام انجام‌شده<textarea name="solution" required maxlength="6000" rows="4">${esc(a.solution)}</textarea></label></fieldset>
      <p>علت نامعلوم را خالی بگذارید. نتیجهٔ ثبت‌شده به دانش قابل بازیابی افزوده می‌شود؛ استفادهٔ خودکار از آن به بازبینی دانش نیاز دارد.</p>
      ${editable?'<button type="button" class="secondary" data-closure-draft>ذخیرهٔ پیش‌نویس</button><p data-draft-result role="status"></p>':""}`;
}

async function openClosureReview(helpers,initial) {
    const {api,esc,modal,toast}=helpers;let review=initial;
    const answers=form=>({checks:Object.fromEntries(review.items.map(i=>[i.id,form.has("check:"+i.id)])),
        problemSummary:form.get("problemSummary")??review.answers.problemSummary,
        cause:form.get("cause")??review.answers.cause,solution:form.get("solution")??review.answers.solution});
    modal("نتیجهٔ رسیدگی "+esc(review.issueKey),closureFormMarkup(review,esc),async form=>{
        if(["PUBLISHED","REOPENED"].includes(review.state))return;
        if(["SUBMITTED","PUBLISHING"].includes(review.state))
            await api("POST","/jira-closure/"+encodeURIComponent(review.id)+"/publish",{});
        else {
            const captured=answers(form);
            review=await api("PUT","/jira-closure/"+encodeURIComponent(review.id)+"/draft",{version:review.version,answers:captured});
            await api("POST","/jira-closure/"+encodeURIComponent(review.id)+"/submit",{version:review.version,answers:captured});
        }
        toast("نتیجه ثبت و کامنت داخلی تأیید شد.");
    });
    document.querySelector("#modal-form [type=submit]").textContent=
        ["PUBLISHED","REOPENED"].includes(review.state)?"بستن":
            ["SUBMITTED","PUBLISHING"].includes(review.state)?"پیگیری و تطبیق کامنت داخلی":"ثبت نهایی و انتشار کامنت داخلی";
    const draft=document.querySelector("[data-closure-draft]");
    if(draft)draft.onclick=async()=>{
        draft.disabled=true;
        try{const form=new FormData(document.querySelector("#modal-form"));
            review=await api("PUT","/jira-closure/"+encodeURIComponent(review.id)+"/draft",{version:review.version,answers:answers(form)});
            document.querySelector("[data-draft-result]").textContent="پیش‌نویس ذخیره شد؛ می‌توانید بعداً ادامه دهید.";
        }catch(error){toast(error.message,"error");}finally{draft.disabled=false;}
    };
}

function openTemplate({api,esc,modal,toast},template) {
    modal("تنظیم اقلام چک‌لیست نتیجه",`
      <p>تغییرات فقط بر چک‌لیست‌های دوره‌های بعد اعمال می‌شوند؛ فرم‌های قبلی قالب خود را حفظ می‌کنند.</p>
      ${template.items.map(i=>`<fieldset><label class="field">عنوان بررسی<input name="label:${esc(i.id)}" required maxlength="200" value="${esc(i.label)}"></label>
        <label class="check"><input name="required:${esc(i.id)}" type="checkbox"${i.required?" checked":""}>الزامی باشد</label>
        <label class="check"><input name="remove:${esc(i.id)}" type="checkbox">از نسخهٔ بعد حذف شود</label></fieldset>`).join("")}
      <label class="field">بررسی‌های جدید، هر عنوان در یک خط<textarea name="newItems" rows="3"></textarea></label>`,async form=>{
        const items=template.items.filter(i=>!form.has("remove:"+i.id)).map(i=>({...i,label:form.get("label:"+i.id),required:form.has("required:"+i.id)}));
        const extra=form.get("newItems").split(/\n/).map(s=>s.trim()).filter(Boolean);
        extra.forEach((label,index)=>items.push({id:"item_"+Date.now()+"_"+index,label,required:true}));
        await api("PUT","/jira-closure/template",{version:template.version,items});toast("نسخهٔ جدید قالب ذخیره شد.");
    });
}
