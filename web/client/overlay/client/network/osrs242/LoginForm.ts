import { isHandheldDevice } from "../../common/utils/DeviceUtil";
import { GameState, LoginIndex } from "../../game/login";

/**
 * The login's name and password as real boxes over the login screen on phones and tablets. The client types into a
 * hidden box it focuses itself, for which Safari on an iPhone doesn't open the keyboard; these the player taps, so it
 * does, and the phone's saved passwords can fill them in. They sit at the top, clear of the keyboard.
 */
const STYLE = `
.tob-login { position: fixed; z-index: 2147483000; left: 50%; top: max(6px, env(safe-area-inset-top)); transform: translateX(-50%); display: flex; flex-wrap: wrap; gap: 8px;
  width: min(560px, calc(100vw - 120px)); box-sizing: border-box; padding: 10px; background: #3e3529; border: 2px solid #5a5245; border-radius: 6px; font: 16px sans-serif; color: #fff; }
.tob-login input { flex: 1 1 170px; min-width: 0; height: 40px; padding: 0 10px; font-size: 16px; color: #fff; background: #1c1812; border: 1px solid #6e6250; border-radius: 4px; box-sizing: border-box; -webkit-user-select: text; user-select: text; }
.tob-login button { flex: 1 1 90px; height: 40px; font: bold 16px sans-serif; color: #ff981f; background: #2b241b; border: 1px solid #6e6250; border-radius: 4px; }
.tob-login div { flex: 1 1 100%; color: #ffff00; }
.tob-login div:empty { display: none; }
@media (orientation: portrait) { .tob-login { width: calc(100vw - 24px); } }
`;

type Client = {
    gameState: GameState;
    loginState: any;
    isOnLoginScreen(): boolean;
    processLoginAction(action: { type: string }): string | undefined;
    sendLoginRequest(): void;
};

export class LoginForm {
    private form?: HTMLFormElement;
    private message?: HTMLDivElement;
    private name!: HTMLInputElement;
    private password!: HTMLInputElement;

    constructor(private readonly client: () => Client | undefined) {}

    update(): void {
        const client = this.client();
        const state = client?.loginState;
        const wanted = !!client && client.isOnLoginScreen() && client.gameState !== GameState.CONNECTING && !state.extension
            && state.loginIndex === LoginIndex.LOGIN_FORM && !state.serverListOpen && !state.worldSelectOpen;
        if (!wanted) return this.close();
        // the client's own hidden box would take the keyboard from these
        state.virtualKeyboardVisible = false;
        if (!this.form) this.open(client!);
        const said = [state.response1, state.response2, state.response3].filter((line) => line && line !== "Enter your username & password.").join(" ");
        if (this.message!.textContent !== said) this.message!.textContent = said;
    }

    private open(client: Client): void {
        const state = client.loginState;
        if (!document.getElementById("tob-login-style")) {
            const style = document.createElement("style");
            style.id = "tob-login-style";
            style.textContent = STYLE;
            document.head.append(style);
        }
        const box = (props: Partial<HTMLInputElement>, set: (value: string) => void) => {
            const input = document.createElement("input");
            Object.assign(input as object, { autocapitalize: "none", spellcheck: false, ...props });
            input.setAttribute("autocorrect", "off");
            for (const type of ["input", "change"]) input.addEventListener(type, () => set(input.value));
            return input;
        };
        this.name = box({ type: "text", name: "username", autocomplete: "username", placeholder: "Username", value: state.username, maxLength: 12 }, (value) => { state.username = value; });
        this.password = box({ type: "password", name: "password", autocomplete: "current-password", placeholder: "Password", value: state.password }, (value) => { state.password = value; });
        const login = document.createElement("button");
        login.type = "submit";
        login.textContent = "Login";
        this.message = document.createElement("div");
        this.form = document.createElement("form");
        this.form.className = "tob-login";
        this.form.append(this.name, this.password, login, this.message);
        for (const type of ["touchstart", "touchmove", "touchend", "mousedown", "mouseup", "click", "keydown", "keyup", "pointerdown"]) {
            this.form.addEventListener(type, (event) => event.stopPropagation());
        }
        this.form.addEventListener("submit", (event) => {
            event.preventDefault();
            state.username = this.name.value;
            state.password = this.password.value;
            (document.activeElement as HTMLElement | null)?.blur?.();
            if (client.processLoginAction({ type: "login" }) === "connect") client.sendLoginRequest();
        });
        document.body.append(this.form);
    }

    private close(): void {
        this.form?.remove();
        this.form = undefined;
    }
}

export function startLoginForm(): void {
    if (typeof document === "undefined" || !isHandheldDevice) return;
    const form = new LoginForm(() => (globalThis as any).__osrsClient);
    setInterval(() => form.update(), 100);
}
