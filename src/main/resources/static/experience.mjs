// Theme, "تنظیمات من" and the first-run guide.
// Everything here is presentation only; it calls no API.
const themeKey = "radpa:theme";
const guideKey = user => "radpa:guide-seen:" + (user || "guest");
const reducedMotion = () => globalThis.matchMedia?.("(prefers-reduced-motion: reduce)").matches;

export function storedTheme(storage = globalThis.localStorage) {
    try {
        return ["light", "dark", "auto"].includes(storage?.getItem(themeKey)) ? storage.getItem(themeKey) : "auto";
    } catch {
        return "auto";
    }
}

export function applyTheme(theme = storedTheme(), root = document.documentElement) {
    const dark = theme === "dark" || theme === "auto" && globalThis.matchMedia?.("(prefers-color-scheme: dark)").matches;
    root.dataset.theme = dark ? "dark" : "light";
    root.dataset.themeChoice = theme;
    document.querySelector('meta[name="theme-color"]')?.setAttribute("content", dark ? "#0f1416" : "#f5f7f8");
}

function setTheme(theme) {
    try { localStorage.setItem(themeKey, theme); } catch {}
    applyTheme(theme);
}

// The real Radpa logo, dropped in with a little bounce and a few gold sparks.
const welcomeArt = '<div class="guide-hello" aria-hidden="true"><img src="/assets/radpa-puzzle-lock-icon.png" alt="">'
    + '<i class="spark s1"></i><i class="spark s2"></i><i class="spark s3"></i><i class="spark s4"></i></div>';

const steps = [
    {title: "به ردپا خوش آمدید", body: "ردپا کنار شما درخواست‌های مشتریان را می‌خواند، سوابق مشابه را پیدا می‌کند و اقدام بعدی را پیشنهاد می‌دهد. چند ثانیه بیشتر طول نمی‌کشد.", art: true},
    {target: '[data-nav="dashboard"]', title: "خانه", body: "هر صبح از اینجا شروع کنید: چند درخواست منتظر شماست و کدام فوری است."},
    {target: '[data-nav="inbox"]', title: "درخواست‌ها", body: "درخواست‌هایی که شرکت‌های بیمه ثبت کرده‌اند. هر درخواست را باز کنید تا مرحله و اقدام بعدی را ببینید."},
    {target: '[data-feature-group="personal"]', title: "میز کار من", body: "یادداشت، یادآور و درخواست‌های ذخیره‌شدهٔ خودتان؛ فقط شما آن‌ها را می‌بینید."},
    {target: "#my-settings", title: "تنظیمات من", body: "ظاهر روشن یا تیره را انتخاب کنید. این راهنما را هم هر وقت خواستید از همین‌جا دوباره ببینید."},
];

function place(card, ring, target) {
    const box = target?.getBoundingClientRect();
    if (!box || !box.width) {
        ring.hidden = true;
        card.classList.add("centered");
        card.style.removeProperty("top");
        card.style.removeProperty("inset-inline-start");
        return;
    }
    ring.hidden = false;
    card.classList.remove("centered");
    const pad = 6;
    Object.assign(ring.style, {top: box.top - pad + "px", left: box.left - pad + "px", width: box.width + pad * 2 + "px", height: box.height + pad * 2 + "px"});
    const wide = innerWidth > 820;
    const top = Math.min(Math.max(16, box.top - 8), innerHeight - card.offsetHeight - 16);
    card.style.top = (wide ? top : Math.min(box.bottom + 14, innerHeight - card.offsetHeight - 16)) + "px";
    card.style.setProperty("inset-inline-start", wide ? (innerWidth - box.left + 18) + "px" : "16px");
}

export function startGuide(user, {force = false} = {}) {
    try {
        if (!force && localStorage.getItem(guideKey(user))) return;
    } catch {}
    document.querySelector(".guide")?.remove();
    const root = document.createElement("div");
    root.className = "guide";
    root.innerHTML = '<div class="guide-scrim"></div><div class="guide-ring" hidden></div>'
        + '<section class="guide-card" role="dialog" aria-modal="true" aria-labelledby="guide-title" tabindex="-1">'
        + '<div class="guide-art"></div><h2 id="guide-title"></h2><p class="guide-body"></p>'
        + '<div class="guide-foot"><div class="guide-dots" aria-hidden="true"></div><div class="guide-actions">'
        + '<button type="button" class="guide-skip">رد کردن</button><button type="button" class="primary guide-next"></button></div></div></section>';
    document.body.append(root);
    const card = root.querySelector(".guide-card"), ring = root.querySelector(".guide-ring");
    const visible = steps.filter(step => !step.target || document.querySelector(step.target)?.offsetParent);
    let index = 0;
    const finish = () => {
        try { localStorage.setItem(guideKey(user), "1"); } catch {}
        root.classList.add("leaving");
        setTimeout(() => root.remove(), reducedMotion() ? 0 : 220);
        removeEventListener("resize", show);
        document.removeEventListener("keydown", keys, true);
    };
    function show() {
        const step = visible[index];
        root.querySelector(".guide-art").innerHTML = step.art ? welcomeArt : "";
        root.querySelector("#guide-title").textContent = step.title;
        root.querySelector(".guide-body").textContent = step.body;
        root.querySelector(".guide-next").textContent = index === visible.length - 1 ? "شروع کار" : "بعدی";
        root.querySelector(".guide-dots").innerHTML = visible.map((_, i) => '<i class="' + (i === index ? "on" : "") + '"></i>').join("");
        card.classList.remove("pop");
        void card.offsetWidth;
        card.classList.add("pop");
        place(card, ring, step.target && document.querySelector(step.target));
        card.focus({preventScroll: true});
    }
    function keys(event) {
        if (event.key === "Escape") { event.preventDefault(); finish(); }
        if (event.key === "Enter" && document.activeElement === card) { event.preventDefault(); next(); }
    }
    function next() {
        if (index === visible.length - 1) return finish();
        index++;
        show();
    }
    root.querySelector(".guide-next").addEventListener("click", next);
    root.querySelector(".guide-skip").addEventListener("click", finish);
    addEventListener("resize", show);
    document.addEventListener("keydown", keys, true);
    show();
}

export function mountMySettings(container, user, {esc, roleLabel}) {
    if (!container || container.querySelector("#my-settings")) return;
    const name = user.username || "";
    container.insertAdjacentHTML("afterbegin", '<div class="me-menu"><button type="button" id="my-settings" class="me-button" aria-haspopup="dialog" aria-expanded="false">'
        + '<span class="me-avatar" aria-hidden="true">' + esc(name.slice(0, 1).toUpperCase() || "؟") + '</span><span class="me-who"><strong><bdi>' + esc(name) + "</bdi></strong><span>" + esc(roleLabel) + "</span></span></button>"
        + '<section class="me-pop" role="dialog" aria-label="تنظیمات من" hidden><h2>تنظیمات من</h2>'
        + '<p class="me-pop-label" id="appearance-label">ظاهر</p><div class="me-seg" role="radiogroup" aria-labelledby="appearance-label">'
        + [["light", "روشن"], ["dark", "تیره"], ["auto", "خودکار"]].map(([id, label]) => '<button type="button" role="radio" data-theme-choice="' + id + '">' + label + "</button>").join("")
        + '</div><button type="button" class="me-pop-row" data-guide-replay>دیدن دوبارهٔ راهنما</button>'
        + '<button type="button" class="me-pop-row danger-text" data-action="logout">خروج از ردپا</button></section></div>');
    const button = container.querySelector("#my-settings"), pop = container.querySelector(".me-pop");
    const sync = () => pop.querySelectorAll("[data-theme-choice]").forEach(item => item.setAttribute("aria-checked", item.dataset.themeChoice === storedTheme()));
    const toggle = open => {
        pop.hidden = !open;
        button.setAttribute("aria-expanded", open);
        if (open) { sync(); pop.querySelector('[aria-checked="true"]')?.focus(); }
    };
    button.addEventListener("click", () => toggle(pop.hidden));
    pop.addEventListener("click", event => {
        const choice = event.target.closest("[data-theme-choice]");
        if (choice) { setTheme(choice.dataset.themeChoice); sync(); }
        if (event.target.closest("[data-guide-replay]")) { toggle(false); startGuide(user.username, {force: true}); }
    });
    document.addEventListener("click", event => { if (!pop.hidden && !event.target.closest(".me-menu")) toggle(false); });
    document.addEventListener("keydown", event => { if (event.key === "Escape" && !pop.hidden) { toggle(false); button.focus(); } });
    globalThis.matchMedia?.("(prefers-color-scheme: dark)").addEventListener?.("change", () => applyTheme());
}
