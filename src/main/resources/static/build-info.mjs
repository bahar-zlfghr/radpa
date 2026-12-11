const target = document.querySelector('#build-info');

if (target) {
    fetch('/api/version', {cache: 'no-store'})
        .then(response => response.ok ? response.json() : Promise.reject())
        .then(info => {
            const revision = info.revision && info.revision !== 'unknown' ? ` · ${info.revision.slice(0, 12)}` : '';
            const builtAt = info.builtAt
                ? new Intl.DateTimeFormat('fa-IR-u-ca-persian', {
                    dateStyle: 'medium', timeStyle: 'medium', timeZone: 'UTC'
                }).format(new Date(info.builtAt)) + ' UTC'
                : 'زمان ساخت نامشخص';
            target.textContent = `نسخه ${info.version}${revision} · ساخت ${builtAt}`;
            target.title = `UTC build timestamp: ${info.builtAt || 'unknown'}`;
        })
        .catch(() => {
            target.textContent = 'اطلاعات نسخه در دسترس نیست';
        });
}
