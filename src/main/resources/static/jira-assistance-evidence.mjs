export function selectedEvidence(text,start,end) {
    const quote=text.slice(start,end);
    if(quote.length<20 || quote.length>2000)throw new Error("بخشی بین ۲۰ تا ۲۰۰۰ کاراکتر از متن اصلی انتخاب کنید.");
    return quote;
}

export function renderRecurringEvidence(e,esc) {
    const percent=value=>new Intl.NumberFormat("fa-IR",{style:"percent",maximumFractionDigits:1}).format(value);
    return `<article class="comment"><p>این گزارش از شواهد فعلی جیرا و تنظیمات فعلی تهیه شده است؛ شباهت عنوان، علت مشترک را اثبات نمی‌کند.</p>
      <p>تعداد منابع قابل بررسی: ${esc(e.sources.length)} · حداقل تکرار: ${esc(e.minimumOccurrences)} · بازه: ${esc(e.windowDays)} روز · آستانه شباهت: ${esc(percent(e.threshold))}</p>
      <p>کمترین شباهت بین دو عنوان: ${e.sources.length>1?esc(percent(e.minimumSimilarity)):"قابل محاسبه نیست؛ حداقل دو منبع لازم است"}؛ نسبت کلمات مشترک به مجموع کلمات متمایز دو عنوان.</p>
      <p>شرط گروه‌بندی: پروژه، محصول و مشتری یکسان و حداقل سه کلمهٔ مشترک در هر زوج عنوان.</p>
      <p>کلمات مشترک تمام عنوان‌ها: ${esc(e.commonWords.join("، ")||"ندارد")}</p>
      ${e.sources.map(s=>`<p><bdi>${esc(s.key)}</bdi> — ${esc(s.title)}<br>پروژه: ${esc(s.project)} · محصول: ${esc(s.product)} · مشتری: ${esc(s.customers)}</p>`).join("")}
      <p>${e.eligible?"شواهد فعلی شرایط گروه‌بندی را دارند؛ ساخت هنگام تأیید دوباره بررسی می‌شود.":"شواهد فعلی برای این گروه کامل یا کافی نیست؛ جست‌وجو را دوباره اجرا کنید."}</p>
      ${e.unavailableSources?`<p>منابع خارج از نتیجهٔ فعلی: ${esc(e.unavailableSources)}؛ ممکن است خارج از بازه یا محدودهٔ دسترسی باشند.</p>`:""}</article>`;
}
