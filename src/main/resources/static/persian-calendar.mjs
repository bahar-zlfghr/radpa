const dayMs = 86_400_000;
const partsFormatter = new Intl.DateTimeFormat("en-u-ca-persian-nu-latn", {
    year: "numeric", month: "numeric", day: "numeric", timeZone: "UTC",
});
const monthFormatter = new Intl.DateTimeFormat("fa-IR-u-ca-persian", {
    year: "numeric", month: "long", timeZone: "UTC",
});
const fullFormatter = new Intl.DateTimeFormat("fa-IR-u-ca-persian", {
    year: "numeric", month: "long", day: "numeric", timeZone: "UTC",
});
const numberFormatter = new Intl.NumberFormat("fa-IR", {useGrouping: false});
const weekdays = ["ش", "ی", "د", "س", "چ", "پ", "ج"];

function parts(time) {
    const result = {};
    for (const {type, value} of partsFormatter.formatToParts(time)) {
        if (type !== "literal") result[type] = Number(value);
    }
    return result;
}

function monthStart(year, month) {
    const estimate = Date.UTC(year + 621, 2, 20) / dayMs + (month - 1) * 31;
    let first = estimate - 16;
    let last = estimate + 16;
    const target = 12 * year + month;
    while (first < last) {
        const middle = Math.floor((first + last) / 2);
        const date = parts(middle * dayMs);
        if (date.year * 12 + date.month < target) first = middle + 1;
        else last = middle;
    }
    return first * dayMs;
}

export function reminderTimestamp(day, time = "09:00") {
    if (!day) return null;
    const [year, month, date] = day.split("-").map(Number);
    const [hour, minute] = time.split(":").map(Number);
    if (!Number.isInteger(year) || year < 1 || year > 9999 || month < 1 || month > 12
        || !Number.isInteger(month) || date < 1 || date > 31 || !Number.isInteger(date)
        || hour < 0 || hour > 23 || !Number.isInteger(hour) || minute < 0 || minute > 59 || !Number.isInteger(minute)) return null;
    const gregorian = new Date(monthStart(year, month) + (date - 1) * dayMs);
    const mapped = parts(gregorian);
    if (mapped.year !== year || mapped.month !== month || mapped.day !== date) return null;
    const local = new Date(0);
    local.setFullYear(gregorian.getUTCFullYear(), gregorian.getUTCMonth(), gregorian.getUTCDate());
    local.setHours(hour, minute, 0, 0);
    return local.getTime();
}

export function calendarMarkup() {
    return `<div class="reminder-schedule" data-persian-calendar>
      <details class="persian-picker">
        <summary><span>تاریخ شمسی</span><strong data-picker-label>انتخاب تاریخ</strong></summary>
        <div class="persian-picker-body">
          <div class="persian-picker-head">
            <button type="button" class="secondary" data-calendar-step="-1" aria-label="ماه قبل">‹</button>
            <strong data-picker-month aria-live="polite"></strong>
            <button type="button" class="secondary" data-calendar-step="1" aria-label="ماه بعد">›</button>
          </div>
          <div class="persian-picker-grid" data-picker-grid></div>
          <button type="button" class="secondary" data-calendar-clear>بدون تاریخ</button>
        </div>
      </details>
      <input type="hidden" name="dueDay">
      <label class="reminder-time">ساعت<input type="time" name="dueTime" value="09:00" dir="ltr"></label>
    </div>`;
}

export function handleCalendarClick(target) {
    const picker = target.closest("[data-persian-calendar]");
    if (!picker) return;
    const input = picker.querySelector("[name=dueDay]");
    const label = picker.querySelector("[data-picker-label]");
    const details = picker.querySelector("details");
    const today = new Date();
    const civilToday = Date.UTC(today.getFullYear(), today.getMonth(), today.getDate());
    const start = parts(civilToday);
    let year = Number(picker.dataset.year) || start.year;
    let month = Number(picker.dataset.month) || start.month;

    const dayButton = target.closest("[data-calendar-day]");
    if (dayButton || target.closest("[data-calendar-clear]")) {
        input.value = dayButton?.dataset.calendarDay || "";
        label.textContent = dayButton
            ? fullFormatter.format(monthStart(year, month) + (Number(dayButton.dataset.day) - 1) * dayMs)
            : "انتخاب تاریخ";
        details.open = false;
        details.querySelector("summary").focus();
    }
    const change = target.closest("[data-calendar-step]");
    if (change) {
        month += Number(change.dataset.calendarStep);
        if (month < 1) { year--; month = 12; }
        if (month > 12) { year++; month = 1; }
    }
    picker.dataset.year = year;
    picker.dataset.month = month;
    const first = monthStart(year, month);
    const leading = (new Date(first).getUTCDay() + 1) % 7;
    const days = (monthStart(month === 12 ? year + 1 : year, month === 12 ? 1 : month + 1) - first) / dayMs;
    picker.querySelector("[data-picker-month]").textContent = monthFormatter.format(first);
    picker.querySelector("[data-picker-grid]").innerHTML = weekdays.map(day => `<span>${day}</span>`).join("")
        + "<span></span>".repeat(leading)
        + Array.from({length: days}, (_, index) => {
            const day = index + 1;
            const key = `${year}-${month}-${day}`;
            const time = first + index * dayMs;
            return `<button type="button" data-calendar-day="${key}" data-day="${day}" aria-pressed="${input.value === key}"
              ${time === civilToday ? 'aria-current="date"' : ""} aria-label="${fullFormatter.format(time)}">${numberFormatter.format(day)}</button>`;
        }).join("");
}
