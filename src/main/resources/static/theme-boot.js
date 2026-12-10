// Applies the saved light/dark choice before first paint (CSP allows only same-origin scripts).
try {
    var choice = localStorage.getItem("radpa:theme");
    var dark = choice === "dark" || (choice !== "light" && matchMedia("(prefers-color-scheme: dark)").matches);
    document.documentElement.dataset.theme = dark ? "dark" : "light";
} catch (error) {
    document.documentElement.dataset.theme = "light";
}
