import {fieldLabels} from "./labels.mjs";
import {jiraReviewConnectUrl} from "./jira.mjs";

// Owns ticket command/review orchestration and ticket dialogs; routes remain in the shell.
export function createTicketWorkspace({api,accept,getState,identity,read,update,render,$,toast,message,reviewMessage,modal,field,esc,go,navigate,pending,reviewRuns,customerMessages}) {
    function notifyCustomerMessage(customer) {
        const feedback = {
            REJECTED: ["messageRejected", "error"],
            POSTING: ["messagePosting", "warning"],
            SENT: ["messageSent", "warning"],
            COMPLETE: ["messageComplete", "info"]
        }[customer?.status];
        if (feedback) toast(reviewMessage(feedback[0]), feedback[1]);
    }

    async function command(t, action, body = {}, {resumeReview = false} = {}) {
        if (pending.has(t.id)) return "in-progress";
        pending.add(t.id);
        try {
            if (read().view === "inbox" && !$("#modal").open) render();
            if (action === "analyze" && t.jira) {
                const review = await api("GET", "/jira-review/session");
                if (review.configured) {
                    if (review.connected) {
                        try {
                            const {state: next, ...result} = await api("POST",
                                "/tickets/" + encodeURIComponent(t.id) + "/jira-review", {version: t.version});
                            accept(next);
                            reviewRuns.set(t.id, result);
                            customerMessages.set(t.id, result.customerMessage);
                            const completed = result.published || result.supportLinks;
                            toast(reviewMessage(completed ? "analyzed" : "publishFailed"), completed ? "info" : "warning");
                            if (result.customerMessage?.status !== "COMPLETE") notifyCustomerMessage(result.customerMessage);
                            return "jira-review";
                        } catch (error) {
                            if (error.status !== 428) throw error;
                        }
                    }
                    if (resumeReview) throw Error(reviewMessage("connectionFailed"));
                    navigate(jiraReviewConnectUrl(t, identity().username));
                    return "connecting";
                }
                if (resumeReview) throw Error(reviewMessage("unavailable"));
            }
            accept(await api('POST', '/tickets/' + encodeURIComponent(t.id) + '/' + action, {version: t.version, ...body}));
        } finally {
            pending.delete(t.id);
        }
    }

    async function analyzeTicket(ticket, resumeReview = false) {
        try {
            const outcome = await command(ticket, "analyze", {}, {resumeReview});
            if (outcome === "connecting" || outcome === "in-progress") return;
            if (read().selected === ticket.id) update({detailTab:"analysis"});
            if (outcome !== "jira-review") toast(message("tickets.analyzed"));
            render();
            if (read().view === "inbox" && read().selected === ticket.id) {
                const heading = $("#desk-tab-content h3");
                heading?.setAttribute("tabindex", "-1");
                heading?.focus({preventScroll: true});
            }
        } catch (error) {
            if (read().view === "inbox") render();
            throw error;
        }
    }

    function newModal() {
        modal('ثبت تیکت نمونه', field('title', 'عنوان درخواست') + '<div class="field"><label for="f-description">شرح مسئله</label><textarea id="f-description" name="description" required maxlength="6000"></textarea></div><div class="field"><label for="f-module">حوزه درخواست</label><select id="f-module" name="module"><option>نامشخص</option><option>صدور</option><option>مالی</option></select></div><label class="check"><input type="checkbox" name="urgent">رسیدگی فوری است</label>', async fd => {
            const result = await api('POST', '/tickets', {
                title: fd.get('title'),
                description: fd.get('description'),
                module: fd.get('module'),
                urgent: fd.has('urgent')
            });
            accept(result.state);
            update({filter:"all",query:"",detailTab:"overview"});
            await go("inbox", getState().tickets.find(t => t.id === result.id)?.key);
            toast(message("tickets.created"));
        });
    }

    function replyModal(t) {
        const keys = t.missing.length ? t.missing : Object.keys(fieldLabels);
        modal('پاسخ درخواست‌کننده', '<p class="small">اطلاعات را با برچسب مشخص وارد کنید؛ مقدار از متن آزاد حدس زده نمی‌شود.</p><div class="form-grid">' + keys.map(k => field(k, fieldLabels[k])).join('') + '</div><div class="field"><label for="f-message">توضیح تکمیلی</label><textarea id="f-message" name="message" maxlength="6000"></textarea></div>', async fd => {
            await command(t, 'reply', {
                text: String(fd.get('message') || ''),
                fields: Object.fromEntries(keys.map(k => [k, String(fd.get(k) || '').trim()]))
            });
            update({detailTab:'comments'});
            toast(message("tickets.replySaved"));
        });
    }

    function resolveModal(t) {
        modal('ثبت نتیجه رسیدگی', '<div class="field"><label for="f-cause">علت مشخص‌شده توسط کارشناس</label><textarea id="f-cause" name="cause" required maxlength="4000"></textarea></div><div class="field"><label for="f-solution">اقدام انجام‌شده و نتیجه</label><textarea id="f-solution" name="solution" required maxlength="6000"></textarea></div><p class="small">کدام اطلاعات در این رسیدگی لازم بود؟</p>' + Object.entries(fieldLabels).map(([k, l]) => '<label class="check"><input name="requirements" type="checkbox" value="' + k + '">' + l + '</label>').join('') + '<label class="check"><input name="technical" type="checkbox">این مورد نیازمند بررسی پشتیبانی فنی بود</label>', async fd => {
            await command(t, 'resolve', {
                cause: fd.get('cause'),
                solution: fd.get('solution'),
                requirements: fd.getAll('requirements'),
                route: fd.has('technical') ? 'technical' : 'support'
            });
            if (read().selected === t.id) update({detailTab:'result'});
            toast(message("tickets.resultSaved"));
        });
    }

    return {command,analyzeTicket,notifyCustomerMessage,newModal,replyModal,resolveModal};
}
