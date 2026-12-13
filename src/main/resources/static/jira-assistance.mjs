import {renderRecurringEvidence,selectedEvidence} from "./jira-assistance-evidence.mjs";
import {jiraStatusLabel} from "./jira-status-labels.mjs";
export async function openJiraAssistance({api,esc,modal,toast,canReviewKnowledge=false,issueKey=""}) {
    const helpers={api,esc,modal,toast,canReviewKnowledge,issueKey};
    const [policy,proposals,training,connection]=await Promise.all([api("GET","/jira-assistance/settings"),api("GET","/jira-assistance/recurring"),api("GET","/jira-assistance/training"),api("GET","/jira-review/session")]);
    const modes=(name,value)=>`<select name="${name}"><option value="MANUAL"${value==="MANUAL"?" selected":""}>با تأیید پشتیبان</option><option value="AUTOMATIC"${value==="AUTOMATIC"?" selected":""}>خودکار</option></select>`;
    modal("پیشنهادها و تنظیمات ردپا",`<div class="jira-editor">
      ${connection.connected?"<p>حساب کارشناس به جیرا متصل است.</p>":!connection.configured?"<p class=\"notice\">اتصال حساب کارشناس روی سرور تنظیم نشده است؛ تنظیمات و پیشنهادهای ذخیره‌شده قابل مشاهده‌اند.</p>":
        `<label class="field">کلید یک تیکت مجاز برای اتصال حساب<input data-connection-key dir="ltr" maxlength="80" value="${esc(issueKey||proposals[0]?.sources[0]?.key||"")}"></label>
        <button type="button" class="secondary" data-assistance-connect>اتصال حساب کارشناس به جیرا</button>`}
      <details class="jira-editor-group" open><summary>تنظیم پیشنهادهای پرتکرار</summary><div>
        <p>گروه‌بندی، پیشنهاد بررسی است و علت مشترک را اثبات نمی‌کند. مقادیر اولیه قابل تغییرند.</p>
        <label class="field">روش ساخت تسک${modes("improvementMode",policy.improvementMode)}</label>
        <div class="form-grid"><label class="field">کلید پروژهٔ مقصد<input name="improvementProject" dir="ltr" maxlength="63" value="${esc(policy.improvementProject)}"></label>
        <label class="field">نوع تسک مقصد<input name="improvementType" required maxlength="80" value="${esc(policy.improvementType)}"></label>
        <label class="field">حداقل تکرار<input name="minimumOccurrences" type="number" min="2" max="100" required value="${policy.minimumOccurrences}"></label>
        <label class="field">بازهٔ بررسی به روز<input name="windowDays" type="number" min="1" max="365" required value="${policy.windowDays}"></label>
        <label class="field">حد شباهت از ۰٫۵ تا ۱<input name="similarity" type="number" min="0.5" max="1" step="0.01" required value="${policy.similarity}"></label></div>
      </div></details>
      <details class="jira-editor-group" open><summary>راهنمای آموزشی و IT Help</summary><div>
        <label class="field">روش ارسال پیام${modes("trainingMode",policy.trainingMode)}</label>
        <label class="field">قالب پیام راهنما<textarea name="trainingTemplate" required rows="4" maxlength="3000">${esc(policy.trainingTemplate)}</textarea></label>
        <p>{guidance} با راهنمای مستند جایگزین می‌شود. گزارش تصمیم و شواهد همیشه داخلی است.</p>
        <label class="check"><input type="checkbox" name="trainingPublic"${policy.trainingPublic?" checked":""}>پیام راهنما علاوه بر کامنت داخلی برای مشتری هم ارسال شود</label>
      </div></details>
      <details class="jira-editor-group"><summary>پیشنهادهای آموزشی مستند</summary><div>
        <p>تشخیص فقط از قواعدی انجام می‌شود که بازبین دانش با شاهد واقعی تأیید کرده است؛ در نبود شاهد یا تعارض، پیام ارسال نمی‌شود.</p>
        <label class="field">کلید تیکت برای بررسی نیاز آموزشی<input name="trainingIssueKey" dir="ltr" value="${esc(issueKey)}" maxlength="80"></label>
        <button type="button" class="secondary" data-training-evaluate>بررسی نیاز آموزشی</button>
        ${canReviewKnowledge?`<button type="button" class="secondary" data-training-rules>قواعد آموزشی و ثبت شاهد تأییدشده</button>`:""}
        ${training.map(t=>`<article class="comment"><h4><bdi>${esc(t.issueKey)}</bdi> · ${esc(jiraStatusLabel(t.state))}</h4>
          <p>سابقه: <bdi>${esc(t.sourceKey)}</bdi></p><blockquote>${esc(t.sourceQuote)}</blockquote><p>${esc(t.body)}</p>
          ${["NEW","REJECTED"].includes(t.state)?`<button type="button" class="secondary" data-training-id="${esc(t.id)}" data-hash="${esc(t.bodyHash)}" data-training-operation="approve">تأیید و ثبت طبق تنظیمات</button>
          <button type="button" class="secondary" data-training-id="${esc(t.id)}" data-training-operation="dismiss">رد پیشنهاد</button>`:""}
          ${t.state==="POSTING"?`<label class="field">شناسه کامنت عمومی ثبت‌شده<input data-training-comment="${esc(t.id)}" inputmode="numeric" maxlength="20"></label>
          <button type="button" class="secondary" data-training-id="${esc(t.id)}" data-training-operation="reconcile">تطبیق ارسال نامعلوم بدون ارسال مجدد</button>`:""}</article>`).join("") || "<p>پیشنهاد آموزشی ثبت نشده است.</p>"}
      </div></details>
      <details class="jira-editor-group"><summary>صف پیشنهادهای پرتکرار</summary><div>
        <button type="button" class="secondary" data-assistance-scan>جست‌وجوی گزارش‌های پرتکرار</button>
        <p data-assistance-result role="status">در حالت خودکار، جست‌وجو می‌تواند طبق تنظیمات ذخیره‌شده تسک بسازد.</p>
        ${proposals.map(p=>`<article class="comment"><h4>${esc(p.product)}</h4><p>منابع: ${p.sources.map(s=>`<bdi>${esc(s.key)}</bdi>`).join("، ")}</p>
          <p>${esc(jiraStatusLabel(p.state))} ${p.jiraKey?`· <bdi>${esc(p.jiraKey)}</bdi> · ثبت داخلی: ${p.internalRecorded?"انجام شد":"نیازمند پیگیری"} · روابط: ${p.linksRecorded?"انجام شد":"نیازمند پیگیری"}`:""}</p>
          <button type="button" class="secondary" data-proposal-evidence="${esc(p.id)}">مشاهدهٔ دلیل پیشنهاد</button>
          <div data-proposal-explanation="${esc(p.id)}" role="status"></div>
          ${p.state!=="DISMISSED"?`<button type="button" class="secondary" data-proposal="${esc(p.id)}" data-operation="approve">${p.jiraKey?"تطبیق و تکمیل ثبت‌ها":"تأیید یا پیگیری ساخت تسک"}</button>`:""}
          ${["NEW","REJECTED"].includes(p.state)?`<button type="button" class="secondary" data-proposal="${esc(p.id)}" data-operation="dismiss">رد پیشنهاد</button>`:""}</article>`).join("") || "<p>پیشنهادی ثبت نشده است.</p>"}
      </div></details></div>`,async form=>{
        await api("PUT","/jira-assistance/settings",{
            improvementMode:form.get("improvementMode"),trainingMode:form.get("trainingMode"),
            improvementProject:form.get("improvementProject").trim(),improvementType:form.get("improvementType").trim(),
            minimumOccurrences:Number(form.get("minimumOccurrences")),windowDays:Number(form.get("windowDays")),
            similarity:Number(form.get("similarity")),trainingTemplate:form.get("trainingTemplate"),trainingPublic:form.has("trainingPublic")
        });toast("تنظیمات ذخیره شد.");
    });
    const run=async(button,path,body={})=>{
        button.disabled=true;
        try {await api("POST",path,body);
            if(!button.isConnected || !document.querySelector("#modal").open)return;
            document.querySelector("#modal").close();await openJiraAssistance(helpers);}
        catch(error){toast(error.status===428?"برای این اقدام، ابتدا حساب Jira را از بخش بررسی یک پرونده متصل کنید.":error.message,"error");button.disabled=false;}
    };
    const connect=document.querySelector("[data-assistance-connect]");
    if(connect)connect.onclick=()=>{
        const key=document.querySelector("[data-connection-key]").value.trim();
        if(!/^[A-Z][A-Z0-9_]*-[0-9]+$/.test(key)){toast("کلید یک تیکت مجاز را وارد کنید.","error");return;}
        location.assign("/jira-review/connect?ticket="+encodeURIComponent(key));
    };
    document.querySelector("[data-assistance-scan]").onclick=e=>run(e.currentTarget,"/jira-assistance/recurring/scan");
    document.querySelector("[data-training-evaluate]").onclick=e=>run(e.currentTarget,"/jira-assistance/training/evaluate",{
        issueKey:document.querySelector('[name="trainingIssueKey"]').value.trim()
    });
    document.querySelectorAll("[data-training-id]").forEach(button=>button.onclick=()=>run(button,
        "/jira-assistance/training/"+encodeURIComponent(button.dataset.trainingId)+"/"+button.dataset.trainingOperation,
        button.dataset.trainingOperation==="reconcile" ? {commentId:document.querySelector('[data-training-comment="'+button.dataset.trainingId+'"]').value.trim()} : {bodyHash:button.dataset.hash}));
    const rulesButton=document.querySelector("[data-training-rules]");
    if(rulesButton) rulesButton.onclick=async()=>{
        try { const rules=await api("GET","/jira-assistance/training-rules");
            document.querySelector("#modal").close();openTrainingRules(helpers,rules);
        } catch(error) {toast(error.status===428?"ابتدا حساب Jira را از پرونده متصل کنید.":error.message,"error");}
    };
    document.querySelectorAll("[data-proposal-evidence]").forEach(button=>button.onclick=async()=>{
        const target=document.querySelector('[data-proposal-explanation="'+button.dataset.proposalEvidence+'"]');
        button.disabled=true;target.textContent="در حال بررسی شواهد فعلی جیرا…";
        try {const evidence=await api("GET","/jira-assistance/recurring/"+encodeURIComponent(button.dataset.proposalEvidence)+"/evidence");
            target.innerHTML=renderRecurringEvidence(evidence,esc);
        } catch(error){target.textContent=error.message;}finally{button.disabled=false;}
    });
    document.querySelectorAll("[data-proposal]").forEach(button=>button.onclick=()=>run(button,
        "/jira-assistance/recurring/"+encodeURIComponent(button.dataset.proposal)+"/"+button.dataset.operation));
}

function openTrainingRules({api,esc,modal,toast},rules) {
    modal("ثبت قاعده آموزشی با شاهد واقعی",`
      <p>با ثبت این فرم، راهنما را به‌عنوان بازبین دانش تأیید می‌کنید. عبارت شاهد باید عیناً در سابقهٔ جیرا موجود باشد.</p>
      <label class="field">محصول<input name="product" required maxlength="255"></label>
      <label class="field">حداقل دو عبارت مشخص، هر کدام در یک خط<textarea name="terms" required rows="3"></textarea></label>
      <p>تمام عبارت‌ها باید در عنوان یا شرح تیکت مقصدِ همین محصول وجود داشته باشند؛ هر عبارت بین ۳ تا ۸۰ کاراکتر است.</p>
      <label class="field">کلید تیکت سابقه<input name="sourceKey" dir="ltr" required maxlength="80"></label>
      <button type="button" class="secondary" data-load-training-evidence>خواندن سابقهٔ تیکت</button>
      <div data-training-evidence role="status"></div>
      <p>پس از خواندن سابقه، متن شاهد را انتخاب کنید. ثبت نهایی به معنی تأیید آموزشی راهنما توسط شماست.</p>
      <label class="field">نقل قول عینی شاهد آموزشی<textarea name="sourceQuote" required minlength="20" maxlength="2000" rows="4"></textarea></label>
      <label class="field">راهنمای آموزشی مورد تأیید<textarea name="guidance" required maxlength="1500" rows="4"></textarea></label>
      <h3>قواعد ثبت‌شده</h3>${rules.map(r=>`<article class="comment"><h4>${esc(r.product)}</h4><p>${esc(r.guidance)}</p>
        <p><bdi>${esc(r.sourceKey)}</bdi> · تأییدکننده: ${esc(r.approvedBy)} · ${r.active?"فعال":"لغوشده"}</p>
        ${r.active?`<button type="button" class="secondary" data-revoke-rule="${esc(r.id)}">لغو اعتبار قاعده</button>`:""}</article>`).join("")}
    `,async form=>{await api("POST","/jira-assistance/training-rules",{
        product:form.get("product"),terms:form.get("terms").split(/\n/).map(s=>s.trim()).filter(Boolean),
        sourceKey:form.get("sourceKey").trim(),sourceQuote:form.get("sourceQuote"),guidance:form.get("guidance")
    });toast("قاعده آموزشی با ثبت بازبین تأیید شد.");});
    const keyInput=document.querySelector('[name="sourceKey"]');
    const evidenceTarget=document.querySelector('[data-training-evidence]');
    const loadButton=document.querySelector('[data-load-training-evidence]');
    let generation=0;
    keyInput.oninput=()=>{generation++;evidenceTarget.replaceChildren();document.querySelector('[name="sourceQuote"]').value="";};
    loadButton.onclick=async()=>{
        const key=keyInput.value.trim();
        const request=++generation;
        loadButton.disabled=true;evidenceTarget.textContent="در حال خواندن سابقه…";
        try {
            const evidence=await api("GET","/jira-assistance/training-evidence/"+encodeURIComponent(key));
            if(request!==generation || !evidenceTarget.isConnected)return;
            const passages=evidence.passages.filter(p=>p.text.length>=20);
            if(!passages.length){evidenceTarget.textContent="متن قابل انتخاب با حداقل ۲۰ کاراکتر پیدا نشد.";return;}
            if(evidence.product)document.querySelector('[name="product"]').value=evidence.product;
            evidenceTarget.innerHTML=`<label class="field">بخش سابقه<select data-evidence-passage>${passages.map((p,i)=>`<option value="${i}">${esc(p.label)}</option>`).join("")}</select></label>
                <label class="field">متن اصلی؛ قسمت مرتبط را انتخاب کنید<textarea data-evidence-text readonly rows="7"></textarea></label>
                <button type="button" class="secondary" data-use-evidence>استفاده از متن انتخاب‌شده</button>
                <p data-evidence-feedback></p>`;
            const text=evidenceTarget.querySelector('[data-evidence-text]');
            const select=evidenceTarget.querySelector('[data-evidence-passage]');
            text.value=passages[0].text;
            select.onchange=()=>{text.value=passages[Number(select.value)].text;};
            evidenceTarget.querySelector('[data-use-evidence]').onclick=()=>{
                try {document.querySelector('[name="sourceQuote"]').value=selectedEvidence(text.value,text.selectionStart,text.selectionEnd);
                    evidenceTarget.querySelector('[data-evidence-feedback]').textContent="شاهد عیناً منتقل شد؛ راهنمای آموزشی را بررسی و تکمیل کنید.";
                }catch(error){evidenceTarget.querySelector('[data-evidence-feedback]').textContent=error.message;}
            };
        }catch(error){if(request===generation)evidenceTarget.textContent=error.message;}
        finally{loadButton.disabled=false;}
    };
    document.querySelectorAll("[data-revoke-rule]").forEach(button=>button.onclick=async()=>{
        button.disabled=true;try{await api("POST","/jira-assistance/training-rules/"+encodeURIComponent(button.dataset.revokeRule)+"/revoke",{});
        button.textContent="اعتبار قاعده لغو شد";}catch(error){toast(error.message,"error");button.disabled=false;}
    });
}
