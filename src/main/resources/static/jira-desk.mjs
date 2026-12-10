import {filterTickets, filters, searchText} from "./desk.mjs";
import {ticketIcon} from "./ticket-icons.mjs";

const jiraFields = ["ticket", "product", "priority", "type", "project", "customers", "status", "labels"];
const filterLabels = {ticket: "ticketQuery", type: "typeFilter"};
const dropdownFields = new Set(["product", "type", "project", "customers", "status"]);

function fieldOptions(issue, name) {
    const value = issue[name] ?? "";
    return (name === "product" || name === "customers" ? value.split("،") : [value])
        .map(option => option.trim()).filter(Boolean);
}

export function jiraOptionsMarkup(values, selected, esc, jiraMessage) {
    const options = [...new Set(values)].sort((left, right) => left.localeCompare(right, "fa"));
    if (selected && !options.includes(selected)) options.unshift(selected);
    return '<option value="">' + esc(jiraMessage("all")) + '</option>' + options.map(option =>
        `<option value="${esc(option)}"${option === selected ? " selected" : ""}>${esc(option)}</option>`).join("");
}

export async function readNextJiraPage(source, read) {
    const page = await read(source.cursor);
    for (const issue of page.issues) {
        if (!source.keys.has(issue.key)) {
            source.keys.add(issue.key);
            source.issues.push(issue);
        }
    }
    source.finished = !page.nextCursor || source.cursors.has(page.nextCursor);
    if (!source.finished) source.cursors.add(page.nextCursor);
    source.cursor = page.nextCursor;
}

export async function jiraDeskPage(source, desk, local, read) {
    const start = desk.page * 10;
    const criteria = jiraFields.map(name => [name, searchText(desk.fields?.[name])])
        .filter(([, value]) => value);
    const matching = () => filterTickets(source.issues.filter(issue => criteria.every(([name, selected]) => {
        if (dropdownFields.has(name)) return fieldOptions(issue, name).some(option => searchText(option) === selected);
        if (name === "labels") return (issue.labels ?? []).some(label => searchText(label) === selected);
        const value = searchText(name === "ticket" ? issue.key + " " + issue.title : issue[name]);
        return selected.split(" ").every(term => value.includes(term));
    })).map(issue => {
        const ticket = local.get(issue.key);
        return {...issue, jira: true, id: ticket?.id, humanStarted: ticket?.humanStarted,
            phase: ticket?.phase ?? (issue.closed ? "resolved" : "new")};
    }), {filter: desk.filter, query: ""});
    let rows = matching();
    const unfiltered = desk.filter === "all" && !criteria.length;
    while (!source.finished && rows.length < start + (unfiltered ? 10 : 11)) {
        await readNextJiraPage(source, read);
        rows = matching();
    }
    return {rows: rows.slice(start, start + 10), next: rows.length > start + 10 || !source.finished};
}

export function renderJiraRows(result, page, pending, error, {esc, fa, jiraMessage}) {
    const label = key => esc(jiraMessage(key));
    if (pending) return `<p class="notice" role="status">${label("listLoading")}</p>`;
    if (error) return `<button type="button" class="secondary" data-jira-list-retry>${label("retry")}</button>`;
    if (!result.rows.length && page === 0) return `<p class="empty">${label("noMatches")}</p>`;
    const fields = ["product", "priority", "type", "project", "customers"];
    return `
      <div class="jira-table-wrap"><table class="jira-table">
        <thead><tr>${["ticket", "status", "radpaStatus", ...fields, "labels", "details"]
            .map(key => `<th scope="col">${label(key)}</th>`).join("")}</tr></thead>
        <tbody>${result.rows.map(row => `<tr>
          <th scope="row"><bdi class="ticket-key">${esc(row.key)}</bdi><span>${esc(row.title)}</span></th>
          <td>${esc(row.status || "—")}</td><td>${esc(result.label(row))}</td>
          ${fields.map(field => `<td>${esc(row[field] || "—")}</td>`).join("")}
          <td class="jira-labels">${row.labels?.length
              ? row.labels.map(value => `<bdi class="jira-label">${esc(value)}</bdi>`).join(" ")
              : "—"}</td>
          <td><button class="secondary ticket-icon" type="button" data-jira-open="${esc(row.key)}"
            aria-label="${label("viewDetails")} ${esc(row.key)}" title="${label("viewDetails")}">${ticketIcon("details")}</button></td>
        </tr>`).join("")}</tbody>
      </table></div>
      ${!result.rows.length ? `<p class="empty">${label("emptyPage")}</p>` : ""}
      <nav class="jira-pagination" aria-label="${label("pagination")}">
        <button class="secondary" type="button" data-jira-page="-1" ${page === 0 ? "disabled" : ""}>${label("previous")}</button>
        <span aria-live="polite">${label("page")} ${fa(page + 1)}</span>
        <button class="secondary" type="button" data-jira-page="1" ${!result.next ? "disabled" : ""}>${label("next")}</button>
      </nav>`;
}

export function renderJiraDesk(desk, body, {esc, jiraMessage}) {
    const label = key => esc(jiraMessage(key));
    return `
      <section class="ticket-list jira-desk" aria-labelledby="queue-title">
        <div class="list-head">
          <div class="queue-heading"><h2 id="queue-title">${label("listTitle")}</h2>
            <div class="actions">
              ${desk.assistanceEnabled ? `<button type="button" class="secondary" data-action="jira-assistance">پیشنهادها و تنظیمات ردپا</button><button type="button" class="secondary" data-action="jira-closures">نتیجهٔ تیکت‌های بسته‌شده</button>` : ""}
              ${desk.emailSettingsLabel ? `<button type="button" class="secondary" data-action="jira-email-settings">${esc(desk.emailSettingsLabel)}</button>` : ""}
              <button type="button" class="secondary" data-jira-refresh>${label("refresh")}</button>
            </div></div>
          <form id="jira-search-form" class="jira-search-form" aria-label="${label("searchLabel")}">
            ${jiraFields.map(name => `<label class="jira-search-field" for="jira-filter-${name}">
              <span>${label(filterLabels[name] ?? name)}</span>
              ${dropdownFields.has(name)
                  ? `<select id="jira-filter-${name}" class="search" name="${name}" data-jira-options>
                      ${jiraOptionsMarkup(desk.options?.[name] ?? [], desk.draft[name], esc, jiraMessage)}
                    </select>`
                  : `<input id="jira-filter-${name}" class="search" type="search" name="${name}" value="${esc(desk.draft[name] ?? "")}"
                      ${name === "labels" ? `placeholder="${label("labelSearch")}" dir="auto"` : ""}>`}
            </label>`).join("")}
            <label class="jira-search-field" for="jira-filter-queue"><span>${label("queue")}</span>
              <select id="jira-filter-queue" class="search" name="filter">
                ${filters.map(([id, name]) => `<option value="${id}" ${(desk.draft.filter ?? desk.filter) === id ? "selected" : ""}>${name}</option>`).join("")}
              </select>
            </label>
            <div class="jira-search-actions">
              <span id="jira-option-status" role="status">${esc(desk.optionStatus ?? "")}</span>
              <button type="submit" class="primary">${label("search")}</button>
            </div>
          </form>
        </div>
        <div id="jira-desk-rows">${body}</div>
      </section>`;
}
