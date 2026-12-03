(() => {
    const key = "architecture-rules-theme";
    const system = window.matchMedia("(prefers-color-scheme: dark)");
    let preference;
    try {
        preference = localStorage.getItem(key);
    } catch {
        // The system preference remains available when storage is disabled.
    }

    const applyTheme = () => {
        const dark = preference ? preference === "dark" : system.matches;
        document.documentElement.dataset.theme = dark ? "dark" : "light";
        document.getElementById("theme")?.setAttribute("aria-pressed", String(dark));
    };

    applyTheme();
    system.addEventListener("change", applyTheme);
    document.addEventListener("DOMContentLoaded", () => {
        const button = document.getElementById("theme");
        button.hidden = false;
        applyTheme();
        button.addEventListener("click", () => {
            preference = document.documentElement.dataset.theme === "dark" ? "light" : "dark";
            try {
                localStorage.setItem(key, preference);
            } catch {
                // The selected theme remains active on this page.
            }
            applyTheme();
        });
    });
})();
