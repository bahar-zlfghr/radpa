import {hasPermission,passwordWithinBcryptLimit} from "./access.mjs";
import {accessDirectory} from "./access-admin.mjs";

export function createAccessWorkspace({identity,api,esc,fa,navIcon,render,toast,message,$,document,isCompact,readForm=form=>new FormData(form)}) {
    let userAccounts=[],roleCatalog=[],permissionCatalog=[];
    let accessScreen={tab:"users",selected:null,query:"",creating:false};
    function usersView() {
        return accessDirectory({screen: accessScreen, users: userAccounts, roles: roleCatalog,
            permissions: permissionCatalog, identity: identity(), esc, fa, icon: navIcon});
    }

    async function loadAccessAdmin() {
        const [roles, permissions, users] = await Promise.all([
            api('GET', '/admin/roles'),
            hasPermission(identity(), 'ROLES_MANAGE') ? api('GET', '/admin/permissions') : Promise.resolve([]),
            hasPermission(identity(), 'USERS_MANAGE') ? api('GET', '/admin/users') : Promise.resolve([])
        ]);
        roleCatalog = roles;
        permissionCatalog = permissions;
        userAccounts = users;
    }


    async function handleClick(e){
        const accessRefresh = e.target.closest('[data-users-refresh], [data-roles-refresh]');
        if (accessRefresh) {
            if (accessRefresh.disabled) return true;
            accessRefresh.disabled = true;
            accessRefresh.classList.add('is-loading');
            try {
                await loadAccessAdmin();
                render();
                toast(accessRefresh.matches('[data-users-refresh]') ? message("users.refreshed") : 'فهرست نقش‌ها به‌روز شد.');
            } finally {
                accessRefresh.classList.remove('is-loading');
                accessRefresh.disabled = false;
            }
            return true;
        }
        const accessSwitch = e.target.closest('[data-access-tab]');
        if (accessSwitch) {
            const tab = accessSwitch.dataset.accessTab;
            accessScreen = {tab, selected: null, query: "", creating: false};
            render();
            $('[data-access-tab="' + tab + '"]')?.focus({preventScroll: true});
            return true;
        }
        const accessItem = e.target.closest('[data-access-select], [data-access-add], [data-access-cancel]');
        if (accessItem) {
            accessScreen.selected = accessItem.dataset.accessSelect ?? accessScreen.selected;
            accessScreen.creating = accessItem.hasAttribute('data-access-add');
            render();
            $('#access-editor-title')?.focus({preventScroll: !isCompact()});
            return true;
        }
    return false;
    }
    async function handleSubmit(e){
        const creatingRole = e.target.matches('#role-create-form');
        if (creatingRole || e.target.matches('.role-edit-form')) {
            e.preventDefault();
            const submit = e.target.querySelector('[type=submit]');
            submit.disabled = true;
            try {
                const form = readForm(e.target);
                const body = {name: String(form.get('name')).trim(), permissions: form.getAll('permissions')};
                if (creatingRole) {
                    body.id = String(form.get('id')).trim().toUpperCase();
                    await api('POST', '/admin/roles', body);
                    accessScreen = {...accessScreen, selected: body.id, creating: false, query: ""};
                } else {
                    await api('PUT', '/admin/roles/' + encodeURIComponent(e.target.dataset.roleId), body);
                }
                await loadAccessAdmin();
                render();
                toast('نقش و مجوزهای آن ذخیره شد.');
            } catch (err) {
                toast(err.message, "error");
            } finally {
                submit.disabled = false;
            }
            return true;
        }
        if (e.target.id === 'user-create-form') {
            e.preventDefault();
            const submit = e.target.querySelector('[type=submit]');
            submit.disabled = true;
            try {
                const form = readForm(e.target);
                if (!passwordWithinBcryptLimit(form.get('password'))) {
                    throw Error(message("users.passwordTooLong"));
                }
                const roles = form.getAll('roles');
                if (!roles.length) throw Error('دست‌کم یک نقش انتخاب کنید.');
                const created = await api('POST', '/admin/users', {username: form.get('username'), password: form.get('password'), roles});
                accessScreen = {...accessScreen, selected: created.username, creating: false, query: ""};
                await loadAccessAdmin();
                render();
                toast(message("users.created"));
            } catch (err) {
                toast(err.message, "error");
            } finally {
                submit.disabled = false;
            }
            return true;
        }
        if (e.target.matches('.user-role-form')) {
            e.preventDefault();
            const submit = e.target.querySelector('[type=submit]');
            submit.disabled = true;
            try {
                const roles = readForm(e.target).getAll('roles');
                if (!roles.length) throw Error('دست‌کم یک نقش انتخاب کنید.');
                await api('PUT', '/admin/users/' + encodeURIComponent(e.target.dataset.username) + '/roles', {roles});
                await loadAccessAdmin();
                render();
                toast(message("users.roleSaved"));
            } catch (err) {
                toast(err.message, "error");
            } finally {
                submit.disabled = false;
            }
            return true;
        }
    return false;
    }
    function handleInput(e){
        if (e.target.id === "access-query") {
            accessScreen.query = e.target.value;
            const next = document.createElement("template");
            next.innerHTML = usersView();
            $('#access-items').replaceChildren(...next.content.querySelector('#access-items').childNodes);
        }
    }
    return {usersView,loadAccessAdmin,handleClick,handleSubmit,handleInput,get roles(){return roleCatalog;}};
}
