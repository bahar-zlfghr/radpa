import {fieldLabels, phases} from "./labels.mjs";
import {hasPermission} from "./access.mjs";

// Owns knowledge search and evaluation reports; shared state is read at call time.
export function createKnowledgeWorkspace({getState,identity,api,refresh,modal,field,toast,message,esc,fa,date,setView,render,exportJson,$}) {
    let knowledgeQuery="",knowledgeFilter="all",knowledgePage=0,evaluationRuns=[];
    function evidenceCards(list) {
        return list.map(e => {
            const k = getState().knowledge.find(k => k.id === e.id);
            return '<article class="evidence-box"><div class="row-meta"><span class="badge">' + (e.verified ? 'سابقه دارای نتیجه ثبت‌شده' : 'نیازمند بررسی کارشناس') + '</span></div><h4>' + esc(e.title) + '</h4><small>' + esc(e.source) + '</small>' + (k?.applicability ? '<p><strong>شرایط کاربرد:</strong> ' + esc(k.applicability) + '</p>' : '') + '<blockquote>' + esc(e.quote) + '</blockquote>' + Object.entries(k?.fieldEvidence || {}).map(([field, quote]) => '<p><strong>شاهد ' + esc(fieldLabels[field]) + ':</strong> ' + esc(quote) + '</p>').join('') + (e.solution ? '<p class="description" style="margin-bottom:0">' + esc(e.solution) + '</p>' : '') + '</article>';
        }).join('');
    }

    function knowledgeView() {
        return '<section class="panel"><div class="row-meta"><div><h2>دانش و شواهد رسیدگی</h2><p>سوابق و شاهدهای ثبت‌شده برای الگوهای پشتیبانی.</p></div>'
            + '</div><label for="knowledge-search">جست‌وجو در همه سوابق</label><input id="knowledge-search" class="search" value="' + esc(knowledgeQuery) + '" placeholder="عنوان، شرح یا منبع…"><div class="filters">' + [['all', 'همه'], ['raw', 'سوابق نیازمند بازبینی'], ['verified', 'دانش تأییدشده']].map(([v, l]) => '<button data-knowledge-filter="' + v + '" class="' + (knowledgeFilter === v ? 'active' : '') + '">' + l + '</button>').join('') + '</div></section><div id="knowledge-results">' + knowledgeRows() + '</div>';
    }

    function knowledgeRows() {
        const list = getState().knowledge.filter(k => (knowledgeFilter === 'all' || (knowledgeFilter === 'verified' ? k.verified : !k.verified)) && [k.title, k.problem, k.source].join(' ').includes(knowledgeQuery));
        const start = knowledgePage * 24;
        const canReview = hasPermission(identity(), 'KNOWLEDGE_REVIEW');
        return '<p>' + fa(list.length) + ' نتیجه · صفحه ' + fa(knowledgePage + 1) + '</p><div class="knowledge-grid">' + list.slice(start, start + 24).map(k => '<article class="panel"><span class="badge">' + (k.verified ? 'دانش تأییدشده' : 'سابقه خام یا خارج از تأیید') + '</span><h3>' + esc(k.title) + '</h3><p>' + esc((k.problem || '').slice(0, 200)) + '</p>' + (k.applicability ? '<p><strong>شرایط کاربرد:</strong> ' + esc(k.applicability) + '</p>' : '') + (k.reviewer ? '<small>بازبین: ' + esc(k.reviewer) + '</small>' : '') + '<details><summary>مشاهده منبع و شواهد</summary><p class="description">' + esc(k.sourceQuote || k.problem) + '</p>' + Object.entries(k.fieldEvidence || {}).map(([field, quote]) => '<p><strong>' + esc(fieldLabels[field]) + ':</strong> ' + esc(quote) + '</p>').join('') + '<small>' + esc(k.source) + '</small></details><div class="actions">' + (canReview && !k.originId ? '<button class="secondary" data-review="' + esc(k.id) + '">بازبینی و تأیید</button><button class="soft" data-evaluate-source="' + esc(k.id) + '">ساخت آزمون از شرح اولیه</button>' : '') + (canReview && k.verified ? '<button class="danger" data-revoke="' + esc(k.id) + '">خارج کردن از تأیید</button>' : '') + '</div></article>').join('') + '</div><div class="actions"><button class="secondary" data-knowledge-page="-1" ' + (knowledgePage === 0 ? 'disabled' : '') + '>قبلی</button><button class="secondary" data-knowledge-page="1" ' + (start + 24 >= list.length ? 'disabled' : '') + '>بعدی</button></div>';
    }

    function reviewModal(k) {
        const source = [k.problem, k.sourceQuote].filter(Boolean).join('\n\n');
        modal('بازبینی دانش', '<p class="notice">تأیید شما اجازه استفاده از این دانش برای درخواست خودکار اطلاعات است. برای هر مورد شاهد مستقیم ثبت کنید.</p><details open><summary>متن سابقه برای استناد</summary><p class="description source-preview">' + esc(source) + '</p></details>' + field('reviewer', 'نام بازبین') + field('title', 'عنوان الگوی منتخب', 'text', k.title) + '<div class="field"><label for="review-problem">شرح کوتاه الگو</label><textarea id="review-problem" name="problem" required maxlength="4000"></textarea></div>' + field('module', 'حوزه درخواست', 'text', k.module || 'نامشخص') + '<div class="field"><label for="review-applicability">شرایط کاربرد و محدودیت تجربه</label><textarea id="review-applicability" name="applicability" required maxlength="2000"></textarea></div>' + field('matchTerms', 'عبارت‌های لازم در تیکت جدید؛ با ویرگول جدا کنید') + '<p class="small">همه عبارت‌ها باید در متن تیکت جدید باشند؛ این شرط جای بررسی کیفیت سابقه را نمی‌گیرد.</p>' + Object.entries(fieldLabels).map(([key, label]) => '<label class="check"><input type="checkbox" name="requirements" value="' + key + '">' + label + '</label><div class="field" data-evidence-field="' + key + '" hidden><label for="evidence-' + key + '">شاهد مستقیم برای ' + label + '</label><textarea id="evidence-' + key + '" name="evidence-' + key + '" maxlength="2000"></textarea></div>').join('') + '<div class="field"><label for="review-quote">شاهد اصلی؛ عین متن سابقه</label><textarea id="review-quote" name="sourceQuote" required maxlength="6000"></textarea></div><div class="field"><label for="review-solution">راهکار ثبت‌شده؛ نقل مستقیم، در نبود آن خالی</label><textarea id="review-solution" name="solution" maxlength="6000"></textarea></div><label class="check"><input name="technical" type="checkbox">پیشنهاد بررسی فنی در این الگو</label>', async fd => {
            const requirements = fd.getAll('requirements');
            await api('POST', '/knowledge/' + k.id + '/review', {
                version: k.version,
                title: fd.get('title'),
                problem: fd.get('problem'),
                module: fd.get('module'),
                reviewer: fd.get('reviewer'),
                applicability: fd.get('applicability'),
                matchTerms: String(fd.get('matchTerms')).split(/[,،\n]/).map(s => s.trim()).filter(Boolean),
                requirements,
                fieldEvidence: Object.fromEntries(requirements.map(key => [key, fd.get('evidence-' + key)])),
                sourceQuote: fd.get('sourceQuote'),
                solution: fd.get('solution'),
                route: fd.has('technical') ? 'technical' : 'support'
            });
            await refresh();
            toast(message("knowledge.approved"));
        });
    }

    function evaluationView() {
        return '<section class="panel"><h2>ارزیابی روی موارد مستقل</h2><p>دامنه منتخب: گزارش خطا بدون نمونه رخداد و مشخصات کاربر درگیر. پاسخ مرجع را تو تعیین می‌کنی؛ موتور آن را هنگام تصمیم‌گیری نمی‌بیند. برای استفاده از یک سابقه واقعی، در دانش پشتیبانی «ساخت آزمون از شرح اولیه» را انتخاب کن.</p><div class="actions"><button class="primary" data-evaluate-new>ثبت مورد ارزیابی</button><button class="secondary" data-evaluation-refresh>خواندن گزارش‌ها</button></div><p class="small">آزمون فنی، کیفیت تصمیم در داده واقعی و کاهش زمان سه سنجش جدا هستند. هیچ نتیجه از پیش تأییدشده‌ای وجود ندارد.</p></section>' + evaluationRuns.map(r => {
            const m = r.report.metrics;
            return '<section class="panel"><h2>' + esc(r.label) + '</h2><p>' + date(r.createdAt) + ' · ' + fa(m.cases) + ' مورد</p><div class="stats">' + [['سؤال درست', m.correctQuestions], ['سؤال اضافی', m.unnecessaryQuestions], ['سؤال جاافتاده', m.missedQuestions], ['وضعیت درست', m.correctPhases]].map(([l, n]) => '<div class="stat"><span>' + l + '</span><strong>' + fa(n) + '</strong></div>').join('') + '</div><p>دقت پرسش‌ها: ' + (m.precision == null ? 'قابل محاسبه نیست' : fa(Math.round(m.precision * 100)) + '٪') + ' · پوشش پرسش‌های لازم: ' + (m.recall == null ? 'قابل محاسبه نیست' : fa(Math.round(m.recall * 100)) + '٪') + '</p>' + r.report.results.map(v => '<details><summary>' + esc(v.input.title) + '</summary><p>سؤال پیش‌بینی‌شده: ' + esc(v.predictedQuestions.map(k => fieldLabels[k]).join('، ') || 'بدون سؤال') + '</p><p>اضافی: ' + esc(v.extra.map(k => fieldLabels[k]).join('، ') || 'ندارد') + ' · جاافتاده: ' + esc(v.missed.map(k => fieldLabels[k]).join('، ') || 'ندارد') + '</p><p>وضعیت: ' + esc(phases[v.phase]) + ' · مرجع: ' + esc(phases[v.input.expectedPhase]) + '</p></details>').join('') + '<p class="small">' + esc(r.report.limitation) + '</p><button class="secondary" data-evaluation-export="' + r.id + '">دریافت گزارش JSON</button></section>';
        }).join('');
    }

    function evaluationModal(k) {
        modal('ثبت آزمون مستقل', field('label', 'عنوان ارزیابی', 'text', 'گزارش خطا · ارزیابی اولیه') + field('title', 'عنوان درخواست', 'text', k?.title || '') + '<div class="field"><label for="eval-description">شرح اولیه قابل مشاهده برای ردپا</label><textarea id="eval-description" name="description" required maxlength="6000">' + esc(k?.problem || '') + '</textarea></div>' + field('module', 'حوزه درخواست', 'text', k?.module || 'نامشخص') + '<label class="check"><input type="checkbox" name="urgent">تیکت فوری است</label><label class="check"><input type="checkbox" name="allowSynthetic">استفاده از دانش ساختگی؛ فقط برای آزمون نمایشی</label><details><summary>اطلاعاتی که از ابتدا در تیکت موجودند</summary>' + Object.entries(fieldLabels).map(([key, label]) => field(key, label)).join('') + '</details><h3>پاسخ مرجع پشتیبان</h3><p class="small">فقط اطلاعاتی را انتخاب کنید که ردپا باید درباره آن‌ها سؤال کند. برای تیکت فوری، سؤال نباید مانع رسیدگی شود.</p>' + Object.entries(fieldLabels).map(([key, label]) => '<label class="check"><input type="checkbox" name="expectedQuestions" value="' + key + '">' + label + '</label>').join('') + '<div class="field"><label for="eval-phase">وضعیت مورد انتظار</label><select id="eval-phase" name="expectedPhase"><option value="support">صف پشتیبان</option><option value="waiting">منتظر اطلاعات</option><option value="ready">پرونده آماده</option></select></div>' + (k ? '<p class="notice">این سابقه و دانش مشتق از آن از مجموعه بازیابی این آزمون حذف می‌شوند. شرح اولیه را بررسی و اطلاعات حاصل از رسیدگی را از ورودی حذف کنید.</p>' : '<p class="notice">این مورد باید مستقل از نمونه‌های آماده‌سازی دانش باشد؛ استقلال آن را شما بررسی می‌کنید.</p>'), async fd => {
            await api('POST', '/evaluations', {
                label: fd.get('label'),
                cases: [{
                    title: fd.get('title'),
                    description: fd.get('description'),
                    module: fd.get('module'),
                    urgent: fd.has('urgent'),
                    allowSynthetic: fd.has('allowSynthetic'),
                    fields: Object.fromEntries(Object.keys(fieldLabels).map(key => [key, String(fd.get(key) || '')]).filter(([, v]) => v.trim())),
                    heldOutSourceId: k?.id || null,
                    expectedQuestions: fd.getAll('expectedQuestions'),
                    expectedPhase: fd.get('expectedPhase')
                }]
            });
            evaluationRuns = await api('GET', '/evaluations');
            setView('evaluation');
            toast(message("evaluation.saved"));
        });
    }


    async function handleClick(e){
        const review = e.target.closest('[data-review]');
        if (review) {reviewModal(getState().knowledge.find(k => k.id === review.dataset.review));return true;}
        const revoke = e.target.closest('[data-revoke]');
        if (revoke) {
            const k = getState().knowledge.find(k => k.id === revoke.dataset.revoke);
            modal('خارج کردن دانش از تأیید', '<p>این دانش در بررسی‌های بعدی مبنای سؤال خودکار نخواهد بود. سوابق قبلی حفظ می‌شوند.</p>', async () => {
                await api('POST', '/knowledge/' + k.id + '/revoke', {version: k.version});
                await refresh();
            });
            return true;
        }
        const evalSource = e.target.closest('[data-evaluate-source]');
        if (evalSource) {evaluationModal(getState().knowledge.find(k => k.id === evalSource.dataset.evaluateSource));return true;}
        if (e.target.closest('[data-evaluate-new]')) {evaluationModal();return true;}
        if (e.target.closest('[data-evaluation-refresh]')) {
            evaluationRuns = await api('GET', '/evaluations');
            render();
            return true;
        }
        const reportExport = e.target.closest('[data-evaluation-export]');
        if (reportExport) {
            exportJson(evaluationRuns.find(r => r.id === reportExport.dataset.evaluationExport), 'radpa-evaluation.json');
            return true;
        }
        const kfilter = e.target.closest('[data-knowledge-filter]');
        if (kfilter) {
            knowledgeFilter = kfilter.dataset.knowledgeFilter;
            knowledgePage = 0;
            render();
            return true;
        }
        const kpage = e.target.closest('[data-knowledge-page]');
        if (kpage) {
            knowledgePage += Number(kpage.dataset.knowledgePage);
            $('#knowledge-results').innerHTML = knowledgeRows();
            return true;
        }
    return false;
    }
    function handleInput(e){
        if (e.target.id === 'knowledge-search') {
            knowledgeQuery = e.target.value;
            knowledgePage = 0;
            $('#knowledge-results').innerHTML = knowledgeRows();
        }
    }
    return {evidenceCards,knowledgeView,knowledgeRows,reviewModal,evaluationView,evaluationModal,handleClick,handleInput,
    get query(){return knowledgeQuery;},set query(value){knowledgeQuery=value;},
    get filter(){return knowledgeFilter;},set filter(value){knowledgeFilter=value;},
    get page(){return knowledgePage;},set page(value){knowledgePage=value;},
    async loadEvaluations(){evaluationRuns=await api("GET","/evaluations");}
    };
}
