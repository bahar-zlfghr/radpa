export async function openJiraAssistance({api,esc,modal,toast}) {
    const [policy,proposals]=await Promise.all([api("GET","/jira-assistance/settings"),api("GET","/jira-assistance/recurring")]);
    const modes=(name,value)=>`<select name="${name}"><option value="MANUAL"${value==="MANUAL"?" selected":""}>با تأیید پشتیبان</option><option value="AUTOMATIC"${value==="AUTOMATIC"?" selected":""}>خودکار</option></select>`;
    modal("پیشنهادها و تنظیمات ردپا",`
      <fieldset><legend>پیشنهاد بهبود برای گزارش‌های پرتکرار</legend>
        <p>گروه‌بندی، پیشنهاد بررسی است و علت مشترک را اثبات نمی‌کند. مقادیر اولیه قابل تغییرند.</p>
        <label class="field">روش ساخت تسک${modes("improvementMode",policy.improvementMode)}</label>
        <div class="form-grid"><label class="field">کلید پروژهٔ مقصد<input name="improvementProject" dir="ltr" maxlength="63" value="${esc(policy.improvementProject)}"></label>
        <label class="field">نوع تسک مقصد<input name="improvementType" required maxlength="80" value="${esc(policy.improvementType)}"></label>
        <label class="field">حداقل تکرار<input name="minimumOccurrences" type="number" min="2" max="100" required value="${policy.minimumOccurrences}"></label>
        <label class="field">بازهٔ بررسی به روز<input name="windowDays" type="number" min="1" max="365" required value="${policy.windowDays}"></label>
        <label class="field">حد شباهت از ۰٫۵ تا ۱<input name="similarity" type="number" min="0.5" max="1" step="0.01" required value="${policy.similarity}"></label></div>
      </fieldset>
      <fieldset><legend>راهنمای آموزشی و IT Help</legend>
        <label class="field">روش ارسال پیام${modes("trainingMode",policy.trainingMode)}</label>
        <label class="field">قالب پیام راهنما<textarea name="trainingTemplate" required rows="4" maxlength="3000">${esc(policy.trainingTemplate)}</textarea></label>
        <p>{guidance} با راهنمای مستند جایگزین می‌شود. گزارش تصمیم و شواهد همیشه داخلی است.</p>
        <label class="check"><input type="checkbox" name="trainingPublic"${policy.trainingPublic?" checked":""}>پیام راهنما علاوه بر کامنت داخلی برای مشتری هم ارسال شود</label>
      </fieldset>
      <section><h3>پیشنهادهای پرتکرار</h3>
        <button type="button" class="secondary" data-assistance-scan>جست‌وجوی گزارش‌های پرتکرار</button>
        <p data-assistance-result role="status">در حالت خودکار، جست‌وجو می‌تواند طبق تنظیمات ذخیره‌شده تسک بسازد.</p>
        ${proposals.map(p=>`<article class="comment"><h4>${esc(p.product)}</h4><p>منابع: ${p.sources.map(s=>`<bdi>${esc(s.key)}</bdi>`).join("، ")}</p>
          <p>${esc(p.state)} ${p.jiraKey?`· <bdi>${esc(p.jiraKey)}</bdi> · ثبت داخلی: ${p.internalRecorded?"انجام شد":"نیازمند پیگیری"} · روابط: ${p.linksRecorded?"انجام شد":"نیازمند پیگیری"}`:""}</p>
          ${p.state!=="DISMISSED"?`<button type="button" class="secondary" data-proposal="${esc(p.id)}" data-operation="approve">${p.jiraKey?"تطبیق و تکمیل ثبت‌ها":"تأیید یا پیگیری ساخت تسک"}</button>`:""}
          ${["NEW","REJECTED"].includes(p.state)?`<button type="button" class="secondary" data-proposal="${esc(p.id)}" data-operation="dismiss">رد پیشنهاد</button>`:""}</article>`).join("") || "<p>پیشنهادی ثبت نشده است.</p>"}
      </section>`,async form=>{
        await api("PUT","/jira-assistance/settings",{
            improvementMode:form.get("improvementMode"),trainingMode:form.get("trainingMode"),
            improvementProject:form.get("improvementProject").trim(),improvementType:form.get("improvementType").trim(),
            minimumOccurrences:Number(form.get("minimumOccurrences")),windowDays:Number(form.get("windowDays")),
            similarity:Number(form.get("similarity")),trainingTemplate:form.get("trainingTemplate"),trainingPublic:form.has("trainingPublic")
        });toast("تنظیمات ذخیره شد.");
    });
    const run=async(button,path)=>{
        button.disabled=true;
        try {await api("POST",path,{});document.querySelector("#modal").close();await openJiraAssistance({api,esc,modal,toast});}
        catch(error){toast(error.status===428?"برای این اقدام، ابتدا حساب Jira را از بخش بررسی یک پرونده متصل کنید.":error.message,"error");button.disabled=false;}
    };
    document.querySelector("[data-assistance-scan]").onclick=e=>run(e.currentTarget,"/jira-assistance/recurring/scan");
    document.querySelectorAll("[data-proposal]").forEach(button=>button.onclick=()=>run(button,
        "/jira-assistance/recurring/"+encodeURIComponent(button.dataset.proposal)+"/"+button.dataset.operation));
}
