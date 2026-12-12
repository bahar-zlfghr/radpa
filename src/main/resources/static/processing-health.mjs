import {hasPermission} from "./access.mjs";

const automationLabels={DISABLED:"خاموش",READY:"آماده",OWNER_UNAVAILABLE:"حساب مسئول در دسترس نیست",OWNER_PERMISSIONS_MISSING:"مجوزهای مسئول کامل نیست"};
export function renderProcessingHealth(snapshot,{esc,fa},error="") {
    const heading='<header><h2>سلامت پیگیری خودکار</h2></header>';
    if(error)return `<section class="dash-card" data-processing-health>${heading}<p role="status">دریافت وضعیت ممکن نشد؛ وضعیت قبلی قابل اتکا نیست.</p></section>`;
    if(!snapshot)return `<section class="dash-card" data-processing-health>${heading}<p>وضعیت هنوز دریافت نشده است.</p></section>`;
    const intake=snapshot.checkpoints.find(item=>item.processor==="JIRA_INTAKE");
    const latestFailure=intake?.lastFailureAt && (!intake.lastSuccessAt || intake.lastFailureAt>intake.lastSuccessAt);
    const success=intake?.lastSuccessAt?new Date(intake.lastSuccessAt).toLocaleString("fa-IR"):"هنوز ثبت نشده";
    const count=value=>fa(Number.isFinite(value)&&value>=0?value:0);
    return `<section class="dash-card" data-processing-health>${heading}
      <p>دریافت دوره‌ای: ${snapshot.intakeEnabled?(latestFailure?"آخرین تلاش ناموفق بود":"فعال"):"خاموش"} · دریافت رویداد: ${snapshot.webhookEnabled?"فعال":"خاموش"}</p>
      <p>اتوماسیون: ${esc(automationLabels[snapshot.automationState]??"وضعیت نامشخص")}</p>
      <p>آخرین دریافت کامل موفق: ${esc(success)}</p>
      <dl class="connection-facts">
        <div><dt>رویدادهای در انتظار</dt><dd>${count(snapshot.backlog.eventsWaiting)}</dd></div>
        <div><dt>تحویل‌های در انتظار</dt><dd>${count(snapshot.backlog.handoversWaiting+snapshot.backlog.handoversProcessing)}</dd></div>
        <div><dt>ارسال‌های تأییدنشده</dt><dd>${count(snapshot.backlog.unconfirmedWrites)}</dd></div>
        <div><dt>تغییر وضعیت باقی‌مانده</dt><dd>${count(snapshot.backlog.pendingTransitions)}</dd></div>
      </dl><p>ارسال تأییدنشده ممکن است هنوز در حال اجرا باشد؛ بدون تعیین نتیجه دوباره ارسال نکنید.</p></section>`;
}
export function createProcessingHealth({api,identity,onChange,clock=Date.now}) {
    let data,error="",lastChecked=null,pending;
    return {
        markup(helpers){return hasPermission(identity(),"PROCESSING_READ")?renderProcessingHealth(data,helpers,error):"";},
        async refresh(force=false){
            if(!hasPermission(identity(),"PROCESSING_READ")){data=undefined;error="";lastChecked=null;return;}
            if(pending)return pending;
            if(!force&&lastChecked!==null&&clock()-lastChecked<30000)return;
            pending=(async()=>{
                try{const next=await api("GET","/processing/health");if(hasPermission(identity(),"PROCESSING_READ")){data=next;error="";}}
                catch{data=undefined;error="unavailable";}
                finally{lastChecked=clock();pending=undefined;onChange();}
            })();
            return pending;
        }
    };
}
