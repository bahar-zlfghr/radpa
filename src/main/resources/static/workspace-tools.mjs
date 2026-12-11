import {dashboardQueue, nextAction, searchText, ticketTitle} from './desk.mjs';

const todayPrompt = 'کارهای امروزم چیست؟';
const casePrompts = ['خلاصهٔ این پرونده', 'پرونده‌های مشابه', 'شواهد فنی چه داریم؟', 'پیش‌نویس پاسخ'];

export function mountWorkspaceTools({read, openTicket, openView, openKnowledge, openCase, esc, fa, icon}) {
    const panel = document.querySelector('#cop');
    const launcher = document.querySelector('#cop-fab');
    const thread = panel.querySelector('.cop-body');
    const chips = panel.querySelector('.cop-chips');
    const contextLabel = panel.querySelector('.cop-context span');
    const detachButton = panel.querySelector('[data-cop-detach]');
    const composer = panel.querySelector('form');
    const input = composer.querySelector('textarea');
    const send = composer.querySelector('button');
    const search = document.querySelector('#spotlight');
    const query = search.querySelector('input');
    const results = search.querySelector('.spotlight-results');
    let activeKey, detached = false, opener, matches = [], activeResult = -1;

    const caseLabel = ticket => `پرونده: ${ticket.key}`;
    const source = label => `<footer class="cop-sources"><span>${esc(label)}</span></footer>`;
    const ticketButton = ticket => `<button type="button" class="cop-result" data-cop-ticket="${esc(ticket.key)}"><span>${esc(ticketTitle(ticket))}</span><bdi>${esc(ticket.key)}</bdi></button>`;
    const action = (label, name) => `<button type="button" class="cop-result" data-cop-view="${name}">${esc(label)}</button>`;
    const card = content => content ? `<div class="cop-card">${content}</div>` : '';

    function syncContext() {
        if (panel.hidden) return;
        const {ticket, views} = read();
        const context = detached ? null : ticket;
        if (context?.key === activeKey && chips.childElementCount) return;
        activeKey = context?.key;
        contextLabel.textContent = context ? caseLabel(context) : 'فضای کاری شما';
        contextLabel.parentElement.classList.toggle('has-ticket', Boolean(context));
        detachButton.hidden = !context;
        const prompts = context ? casePrompts : [todayPrompt, 'جست‌وجو در دانش پشتیبانی'];
        if (views.includes('reminders')) prompts.push('یادآورهای من');
        if (views.includes('notes')) prompts.push('یادداشت تازه');
        chips.innerHTML = prompts.map(prompt => `<button type="button" data-cop-prompt="${esc(prompt)}">${esc(prompt)}</button>`).join('');
    }

    function resetConversation() {
        thread.innerHTML = `<div class="cop-welcome"><h3>سلام، ${esc(read().name)}</h3><p>دربارهٔ پرونده‌ها، سوابق، شواهد فنی و کارهای امروزتان بپرسید.</p></div>`;
        detached = false;
        chips.replaceChildren();
        syncContext();
    }

    function showChat(trigger) {
        if (panel.hidden) {
            opener = trigger instanceof HTMLElement ? trigger : document.activeElement;
            panel.hidden = false;
            launcher.setAttribute('aria-expanded', 'true');
            if (!thread.childElementCount) resetConversation();
            syncContext();
        }
        input.focus();
    }

    function closeChat() {
        panel.hidden = true;
        launcher.setAttribute('aria-expanded', 'false');
        (opener?.isConnected ? opener : launcher).focus();
    }

    function reply(question) {
        const {tickets, knowledge, ticket, reminderCounts, views} = read();
        const term = searchText(question);
        const key = term.match(/\b[a-z][a-z0-9_]*-\d+\b/i)?.[0];
        const item = key ? tickets.find(row => searchText(row.key) === key) : detached ? null : ticket;
        if (/یادداشت/.test(term) && views.includes('notes')) {
            return `<p>یادداشت‌های شخصی را می‌توانید در میز کار خود ثبت کنید.</p>${card(action('باز کردن یادداشت‌ها', 'notes'))}`;
        }
        if (/یادآور|یادم بنداز/.test(term) && views.includes('reminders')) {
            return `<p>${fa(reminderCounts.today)} یادآور برای امروز و ${fa(reminderCounts.overdue)} یادآور با موعد گذشته دارید.</p>${card(action('باز کردن یادآورها', 'reminders'))}${source('میز کار من')}`;
        }
        if (/امروز|کارهای/.test(term)) {
            const pending = tickets.filter(row => dashboardQueue(row) === 'attention').sort((a, b) => Number(b.urgent) - Number(a.urgent));
            return `<p>${fa(pending.length)} پرونده در صف نیازمند اقدام است.</p>${card(pending.slice(0, 3).map(ticketButton).join(''))}${source('صف درخواست‌ها')}`;
        }
        if (/مشابه|سابقه|شواهد|لاگ/.test(term)) {
            if (!item) return '<p>برای دیدن سوابق یا شواهد، یک پرونده باز کنید یا شمارهٔ آن را بنویسید.</p>';
            const evidence = [...(item.evidence || []), ...(item.suggestions || []).flatMap(suggestion => suggestion.evidence || [])];
            const titles = [...new Set(evidence.map(entry => entry.title).filter(Boolean))].slice(0, 4);
            return `<p>${titles.length ? 'شواهد ثبت‌شده برای این پرونده' : 'در دادهٔ در دسترس این پرونده، شاهد مرتبطی ثبت نشده است.'}</p>`
                + (titles.length ? `<ul>${titles.map(title => `<li>${esc(title)}</li>`).join('')}</ul>` : '')
                + card(ticketButton(item)) + source(caseLabel(item));
        }
        if (/پیش\s*نویس|پاسخ/.test(term)) {
            if (!item) return '<p>برای دیدن پیش‌نویس پاسخ، ابتدا یک پرونده باز کنید.</p>';
            return `<p>پیشنهاد ثبت‌شدهٔ ردپا را می‌توانید در بخش پاسخ‌های همین پرونده بررسی کنید.</p><div class="cop-card"><button class="cop-result" type="button" data-cop-replies="${esc(item.key)}">دیدن پاسخ‌های پرونده</button></div>${source(caseLabel(item))}`;
        }
        if ((key || /خلاصه|پرونده/.test(term)) && item) {
            const [status, guidance] = nextAction(item);
            return `<p><strong>${esc(ticketTitle(item))}</strong></p><p>${esc(item.description?.slice(0, 450) || 'شرحی برای نمایش در دسترس نیست.')}</p><p>${esc(status)}. ${esc(guidance)}</p>${card(ticketButton(item))}${source(caseLabel(item))}`;
        }
        const keywords = term.split(/\s+/).filter(word => word.length > 2);
        const records = keywords.length ? knowledge.filter(record => record.verified && keywords.some(word => searchText(record.title).includes(word))).slice(0, 4) : [];
        if (records.length) {
            return `<p>این موارد در دانش تأییدشدهٔ ردپا پیدا شدند.</p>${card(records.map(record => `<button class="cop-result" type="button" data-cop-knowledge="${esc(record.title)}">${esc(record.title)}</button>`).join(''))}${source('دانش تأییدشده')}`;
        }
        return '<p>در داده‌های در دسترس پاسخی برای این پرسش پیدا نکردم. می‌توانید شمارهٔ یک پرونده یا عنوان سابقه را بفرستید.</p>'
            + (views.includes('knowledge') ? card(action('جست‌وجو در دانش پشتیبانی', 'knowledge')) : '');
    }

    function updateComposer() {
        input.style.height = 'auto';
        input.style.height = `${Math.min(input.scrollHeight, 120)}px`;
        send.disabled = !input.value.trim();
    }

    function ask(raw) {
        const question = raw.trim();
        if (!question) return;
        thread.querySelector('.cop-welcome')?.remove();
        thread.insertAdjacentHTML('beforeend', `<div class="cop-message cop-user">${esc(question)}</div><div class="cop-message cop-reply">${reply(question)}</div>`);
        thread.scrollTop = thread.scrollHeight;
        input.value = '';
        updateComposer();
        input.focus();
    }

    function drawResults() {
        const {tickets, personal, knowledge, views} = read();
        const term = searchText(query.value);
        const find = value => searchText(value).includes(term);
        const groups = [
            ['پرونده‌ها', tickets.filter(ticket => find(`${ticket.key} ${ticketTitle(ticket)}`)).slice(0, term ? 5 : 3)
                .map(ticket => [ticketTitle(ticket), ticket.key, 'inbox', () => openTicket(ticket.key)])],
            ['دانش پشتیبانی', views.includes('knowledge') && term ? knowledge.filter(record => find(record.title)).slice(0, 3)
                .map(record => [record.title, '', 'book', () => openKnowledge(record.title, record.verified)]) : []],
            ['یادداشت‌ها', views.includes('notes') && term ? personal.notes.filter(note => find(note.text)).slice(0, 3)
                .map(note => [note.text.slice(0, 90), '', 'note', () => openView('notes')]) : []],
            ['اقدام‌ها', [['پرسیدن از دستیار ردپا', '', 'spark', () => { showChat(); if (query.value.trim()) ask(query.value); }],
                ...[['notes', 'یادداشت تازه', 'note'], ['reminders', 'یادآور تازه', 'bell']].filter(([view, label]) => views.includes(view) && find(label))
                    .map(([view, label, symbol]) => [label, '', symbol, () => openView(view)])]],
        ];
        matches = [];
        results.innerHTML = groups.filter(([, items]) => items.length).map(([label, items]) => `<section><h2>${label}</h2>${items.map(([title, detail, symbol, run]) => {
            const index = matches.push(run) - 1;
            return `<button type="button" class="spotlight-result" data-spot-result="${index}">${icon(symbol)}<span>${esc(title)}</span>${detail ? `<bdi>${esc(detail)}</bdi>` : ''}</button>`;
        }).join('')}</section>`).join('');
        activeResult = -1;
    }

    function showSearch() {
        if (search.open) return;
        query.value = '';
        drawResults();
        search.showModal();
        query.focus();
    }

    function selectResult(index) {
        if (!matches[index]) return;
        search.close();
        void matches[index]();
    }

    launcher.addEventListener('click', event => showChat(event.currentTarget));
    document.addEventListener('click', event => {
        const trigger = event.target.closest('[data-cop-open]');
        if (trigger && trigger !== launcher) showChat(trigger);
        if (event.target.closest('[data-spot-open]')) showSearch();
    });
    panel.addEventListener('click', event => {
        const button = event.target.closest('button');
        if (!button) return;
        if (button.hasAttribute('data-cop-close')) closeChat();
        if (button.hasAttribute('data-cop-new')) { resetConversation(); input.value = ''; updateComposer(); input.focus(); }
        if (button.hasAttribute('data-cop-detach')) { detached = true; syncContext(); input.focus(); }
        if (button.dataset.copPrompt) ask(button.dataset.copPrompt);
        if (button.dataset.copTicket) void openTicket(button.dataset.copTicket);
        if (button.dataset.copReplies) void openCase(button.dataset.copReplies, 'comments');
        if (button.dataset.copView) void openView(button.dataset.copView);
        if (button.dataset.copKnowledge) void openKnowledge(button.dataset.copKnowledge);
    });
    composer.addEventListener('submit', event => { event.preventDefault(); ask(input.value); });
    input.addEventListener('input', updateComposer);
    input.addEventListener('keydown', event => {
        if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) { event.preventDefault(); ask(input.value); }
    });
    query.addEventListener('input', drawResults);
    search.addEventListener('click', event => {
        const button = event.target.closest('[data-spot-result]');
        if (button) selectResult(Number(button.dataset.spotResult));
        else if (event.target === search) search.close();
    });
    search.querySelector('form').addEventListener('submit', event => {
        if (activeResult >= 0) { event.preventDefault(); event.stopPropagation(); selectResult(activeResult); }
        else search.close();
    });
    query.addEventListener('keydown', event => {
        if (!['ArrowDown', 'ArrowUp'].includes(event.key) || !matches.length) return;
        event.preventDefault();
        const step = event.key === 'ArrowDown' ? 1 : -1;
        activeResult = activeResult < 0 && step < 0 ? matches.length - 1 : (activeResult + step + matches.length) % matches.length;
        results.querySelector('[data-highlight]')?.removeAttribute('data-highlight');
        const button = results.querySelector(`[data-spot-result="${activeResult}"]`);
        button.setAttribute('data-highlight', '');
        button.scrollIntoView({block: 'nearest'});
    });
    document.addEventListener('keydown', event => {
        if (event.defaultPrevented || event.isComposing || document.querySelector('dialog[open]:not(#spotlight), .guide-card')) return;
        const key = event.key.toLowerCase();
        if ((event.ctrlKey || event.metaKey) && !event.altKey && ['j', 'k'].includes(key)) {
            event.preventDefault();
            if (key === 'j') { if (search.open) search.close(); showChat(); }
            else showSearch();
        } else if (key === 'escape' && !panel.hidden && !search.open) closeChat();
    });
    return syncContext;
}
