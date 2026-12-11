// Brand intro plays once per browser tab; it never blocks typing.
const intro = document.querySelector("#login-intro");
try {
    if (sessionStorage.getItem("radpa:intro-seen")) {
        intro?.remove();
        document.body.classList.add("intro-seen");
    } else {
        sessionStorage.setItem("radpa:intro-seen", "1");
        const skip = () => { intro?.remove(); document.body.classList.add("intro-seen"); };
        setTimeout(skip, 2900);
        intro?.addEventListener("click", skip);
        addEventListener("keydown", skip, {once: true});
    }
} catch {
    intro?.remove();
}

const form = document.querySelector("#login-form");
const password = document.querySelector("#password");
const toggle = document.querySelector("#password-toggle");
const error = document.querySelector("#login-error");
const submit = form.querySelector('button[type="submit"]');
const statusMessage = document.querySelector("#login-status");
const setup = document.querySelector("#login-setup");
const retry = document.querySelector("#login-retry");
const ssoLogin = document.querySelector("#sso-login");

function openWorkspace() {
  location.replace("/" + (location.hash || "#dashboard"));
}

async function checkSession() {
  statusMessage.hidden = false;
  statusMessage.textContent = "در حال بررسی وضعیت ورود…";
  retry.hidden = true;
  try {
    const response = await fetch("/api/session/status", { cache: "no-store" });
    if (!response.ok) throw new Error();
    const session = await response.json();
    if (session.signedIn) return openWorkspace();
    statusMessage.hidden = true;
    setup.hidden = session.configured || session.loginMode === "oidc";
    ssoLogin.hidden = session.loginMode !== "oidc";
    form.hidden = session.loginMode === "oidc" || !session.configured;
  } catch {
    statusMessage.textContent = "وضعیت ورود از سرور ردپا دریافت نشد.";
    retry.hidden = false;
  }
}

toggle.addEventListener("click", () => {
  const visible = password.type === "password";
  password.type = visible ? "text" : "password";
  toggle.setAttribute("aria-pressed", visible);
  toggle.textContent = visible ? "پنهان کردن" : "نمایش رمز";
});

form.addEventListener("submit", async event => {
  event.preventDefault();
  error.hidden = true;
  submit.disabled = true;
  submit.textContent = "در حال ورود…";
  try {
    const response = await fetch("/api/session/login", {
      method: "POST",
      headers: {"X-Radpa-Client": "mvp", "Content-Type": "application/json"},
      body: JSON.stringify(Object.fromEntries(new FormData(form))),
      cache: "no-store",
    });
    if (!response.ok) {
      const { message } = await response.json();
      throw new Error(message || "ورود انجام نشد.");
    }
    password.value = "";
    openWorkspace();
  } catch (failure) {
    error.textContent = failure instanceof TypeError ? "ارتباط با ردپا برقرار نشد. دوباره تلاش کنید." : failure.message;
    error.hidden = false;
    submit.disabled = false;
    submit.textContent = "ورود به میز کار";
  }
});

retry.addEventListener("click", checkSession);
void checkSession();

// Lock-screen clock, as in the B+ design.
const clock = document.querySelector("#login-clock");
const date = document.querySelector("#login-date");
const clockFormat = new Intl.DateTimeFormat("fa-IR", {hour: "2-digit", minute: "2-digit"});
const dateFormat = new Intl.DateTimeFormat("fa-IR-u-ca-persian", {weekday: "long", day: "numeric", month: "long"});
const tick = () => {
    const now = new Date();
    clock.textContent = clockFormat.format(now);
    date.textContent = dateFormat.format(now);
};
tick();
setInterval(tick, 15_000);
