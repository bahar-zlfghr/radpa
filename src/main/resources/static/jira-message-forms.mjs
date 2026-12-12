export function createJiraMessageForms({api,readForm=element=>new FormData(element),setSettings,jiraCustomerMessages,notifyCustomerMessage,toast,reviewMessage,renderOpenTicket}) {
    const customerMessagePath=id=>"/tickets/"+encodeURIComponent(id)+"/jira-review/customer-message";
    async function handleSubmit(e){
        if (e.target.matches(".jira-customer-message-form, #jira-message-settings-form")) {
            e.preventDefault();
            const element = e.target;
            const submit = element.querySelector("[type=submit]");
            if (submit.disabled) return true;
            submit.disabled = true;
            try {
                const form = readForm(element);
                if (element.id === "jira-message-settings-form") {
                    const settings = Object.fromEntries(["acknowledgement", "clarification"].map(kind => [kind, {
                        mode: form.get(kind + "Mode"), template: form.get(kind + "Template")
                    }]));
                    setSettings(await api("PUT", "/jira-review/message-settings", settings));
                    toast(reviewMessage("messageSettingsSaved"));
                } else {
                    const {ticketId, token} = element.dataset;
                    const reconciliation = element.hasAttribute("data-reconcile");
                    const {message: customer} = await api("POST", customerMessagePath(ticketId) + (reconciliation ? "/reconcile" : ""),
                        reconciliation ? {commentId: form.get("commentId"), abandon: false} : {
                            token, body: form.get("body"), retryTransition: element.hasAttribute("data-retry-transition")
                        });
                    if (customer?.token) customer.body = form.get("body");
                    jiraCustomerMessages.set(ticketId, customer);
                    notifyCustomerMessage(customer);
                }
                if (element.isConnected) renderOpenTicket();
            } catch (error) {
                toast(error.message, "error");
            } finally {
                submit.disabled = false;
            }
            return true;
        }
        return false;
    }
    function handleInput(e){
        const customerForm = e.target.closest(".jira-customer-message-form[data-token]");
        if (customerForm && e.target.name === "body") {
            const customer = jiraCustomerMessages.get(customerForm.dataset.ticketId);
            if (customer?.token === customerForm.dataset.token) customer.body = e.target.value;
            return true;
        }
        return false;
    }
    return {handleSubmit,handleInput};
}
