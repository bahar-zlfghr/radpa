import {hasPermission} from "./access.mjs";
import {jiraOptionsMarkup} from "./jira-desk.mjs";
import {jiraStatusLabel} from "./jira-status-labels.mjs";

export function createSettingsWorkspace({getState,identity,api,modal,toast,esc,navIcon,icon,emailMessage,jiraMessage,document}) {
    function settingsView() {
        const tools = [
            ...(hasPermission(identity(), "TICKETS_WRITE") ? [
                ["jira-assistance", "spark", "پیشنهادها و تنظیمات ردپا", "قواعد بررسی و پیشنهادهای پرتکرار"],
                ["jira-closures", "check", "نتیجهٔ تیکت‌های بسته‌شده", "مرور و ثبت نتیجهٔ پرونده‌ها"],
            ] : []),
            ["jira-email-settings", "bell", emailMessage("title"), "گیرنده، الگو و فیلترهای اعلان"],
        ];
        const jiraTools = hasPermission(identity(), "JIRA_READ") ? `<section class="settings-section" aria-labelledby="jira-tools-title">
            <h2 id="jira-tools-title">ابزارهای Jira و ردپا</h2>
            <div class="settings-link-list">${tools.map(([action, symbol, title, description]) => `<button type="button" class="settings-link" data-action="${action}">
                <span class="settings-link-icon">${navIcon(symbol)}</span><span class="settings-link-text"><strong>${esc(title)}</strong><small>${description}</small></span>${icon("arrow")}
            </button>`).join("")}</div>
        </section>` : "";
        if (!hasPermission(identity(), "SETTINGS_MANAGE")) return jiraTools;
        return jiraTools + `<section class="settings-section">
            <h2>گردش کار درخواست‌ها</h2>
            <form id="settings-form" class="settings-box">
                <div class="settings-line"><div class="field"><label for="wait-minutes">مهلت تکمیل اطلاعات به دقیقه</label>
                <input id="wait-minutes" name="waitMinutes" type="number" min="1" max="10080" required value="${getState().settings.waitMinutes}"></div>
                <button class="primary" type="submit">ذخیره</button></div>
                <p class="small">پس از پایان مهلت، پروندهٔ ناقص به صف پشتیبان می‌رود. تغییر مهلت برای انتظارهای بعدی اعمال می‌شود.</p>
            </form></section>
            <details class="settings-box settings-demo"><summary>محیط نمونه و پشتیبان</summary>
                <p class="small">بازنشانی، داده‌های همین محیط را با نمونهٔ اولیه جایگزین می‌کند.</p>
                <div class="actions"><button type="button" class="secondary" data-action="advance">جلو بردن زمان نمونه</button>
                <button type="button" class="secondary" data-action="export">دریافت پشتیبان JSON</button>
                <button type="button" class="danger" data-action="reset">بازنشانی محیط نمونه</button></div>
            </details>`;
    }

    async function openJiraEmailSettings() {
        const [{configured, preferences}, options, deliveries] = await Promise.all([
            api("GET", "/jira-email/settings"),
            api("GET", "/integrations/jira/desk/options").catch(() => null),
            api("GET", "/jira-email/deliveries")
        ]);
        const label = key => esc(emailMessage(key));
        const fields = ["priority", "type", "product", "project", "customers"];
        const data = `<div class="jira-editor">
          ${configured ? "" : `<p class="notice">${label("unconfigured")}</p>`}
          <details class="jira-editor-group" open><summary>محتوای اعلان</summary><div>
          <label class="check"><input type="checkbox" name="enabled"${preferences.enabled ? " checked" : ""}>${label("enabled")}</label>
          <label class="field">${label("recipient")}<input type="email" name="email" maxlength="254" dir="ltr" value="${esc(preferences.email)}"></label>
          <label class="field">${label("subject")}<input name="subject" required maxlength="180" value="${esc(preferences.subject)}"></label>
          <label class="field">${label("body")}<textarea name="body" required maxlength="4000" rows="4">${esc(preferences.body)}</textarea></label>
          <p class="small">${label("variables")}</p>
          </div></details>
          <details class="jira-editor-group"><summary>${label("filters")}</summary><div class="jira-email-filters">
            <p class="small">${label("filterRule")}</p>
            ${!options?.complete ? `<p class="notice">${label("optionsUnavailable")}</p>` : ""}
            <div class="form-grid">${fields.map(name => `<label class="field">${esc(jiraMessage(name))}
              <select name="${name}">${jiraOptionsMarkup(options?.[name] ?? [], preferences.filters[name], esc, jiraMessage)}</select>
            </label>`).join("")}</div>
          </div></details>
          <details class="jira-editor-group"><summary>وضعیت ارسال اعلان‌ها</summary><div>
          ${deliveries.length ? deliveries.map(d=>`<article class="comment"><bdi>${esc(d.issueId)}</bdi>
            <p>${esc(d.subject)} · <bdi>${esc(d.recipient)}</bdi></p><p data-delivery-state>${esc(jiraStatusLabel(d.status))}</p>
            ${["FAILED","SENDING"].includes(d.status) ? `<p>پس از یک دقیقه و بررسی سامانهٔ ایمیل، نتیجه را مشخص کنید؛ ایمیل دوباره ارسال نمی‌شود.</p>
            <button type="button" class="secondary" data-email-reconcile="${esc(d.issueId)}" data-sent="true">ارسال را تأیید می‌کنم</button>
            <button type="button" class="secondary" data-email-reconcile="${esc(d.issueId)}" data-sent="false">پایان پیگیری بدون ارسال مجدد</button>` : ""}</article>`).join("") : "<p>هنوز اعلانی ثبت نشده است.</p>"}
          </div></details></div>`;
        modal(label("title"), data, async form => {
            await api("PUT", "/jira-email/settings", {
                enabled: form.has("enabled"), email: form.get("email"), subject: form.get("subject"), body: form.get("body"),
                filters: Object.fromEntries(fields.map(name => [name, form.get(name)]))
            });
            toast(emailMessage("saved"));
        });
        document.querySelectorAll("[data-email-reconcile]").forEach(button=>button.onclick=async()=>{
            button.disabled=true;
            try {
                const rows=await api("POST","/jira-email/deliveries/"+encodeURIComponent(button.dataset.emailReconcile)+"/reconcile",{sent:button.dataset.sent==="true"});
                const row=rows.find(r=>r.issueId===button.dataset.emailReconcile);
                button.closest("article").querySelector("[data-delivery-state]").textContent=jiraStatusLabel(row?.status);
                button.closest("article").querySelectorAll("button").forEach(b=>b.disabled=true);
            } catch(error) { toast(error.message,"error");button.disabled=false; }
        });
    }

    return {settingsView,openJiraEmailSettings};
}
