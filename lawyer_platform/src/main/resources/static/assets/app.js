function appState() {
    return {
        token: null,
        userEmail: null,
        role: null,
        loginMessage: "",
        get authHeaders() {
            return this.token ? JSON.stringify({ Authorization: "Bearer " + this.token }) : "{}";
        },
        init() {
            const saved = localStorage.getItem("lp_token");
            if (saved) this.applyToken(saved);
        },
        applyToken(token) {
            this.token = token;
            localStorage.setItem("lp_token", token);
            try {
                const payload = JSON.parse(atob(token.split(".")[1]));
                this.userEmail = payload.sub || null;
                this.role = payload.roles && payload.roles.length ? payload.roles[0] : null;
            } catch (e) {
                this.userEmail = null;
                this.role = null;
            }
        },
        async login(event) {
            const form = new FormData(event.target);
            const response = await fetch("/api/auth/login", {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({
                    email: form.get("email"),
                    password: form.get("password")
                })
            });
            if (!response.ok) {
                this.loginMessage = "Ошибка входа или email не подтвержден.";
                return;
            }
            const data = await response.json();
            this.applyToken(data.accessToken);
            this.loginMessage = "Успешный вход.";
        },
        logout() {
            this.token = null;
            this.userEmail = null;
            this.role = null;
            localStorage.removeItem("lp_token");
            this.loginMessage = "Вы вышли из аккаунта.";
        }
    };
}
