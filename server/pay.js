"use strict";

// Only the fragment is read. No lookup, analytics or payment confirmation request.
function details(hash) {
    const params = new URLSearchParams(hash.slice(1));
    const phone = params.get("p"), kop = params.get("k");
    const bank = params.get("b"), name = params.get("n");
    const valid = s => s && s.length <= 40 && /^[\p{L}\p{M}0-9 .’'&()«»-]+$/u.test(s) && /\p{L}/u.test(s);
    if (!/^79[0-9]{9}$/.test(phone) || !/^[1-9][0-9]{0,15}$/.test(kop) || Number(kop) > 1e15 ||
        !valid(bank) || !valid(name) || Array.from(params).length !== 4) return null;
    const padded = kop.padStart(3, "0");
    const amount = padded.slice(0,-2) + (padded.endsWith("00") ? "" : "." + padded.slice(-2));
    let tbank = null;
    if (bank === "Т-Банк" || bank === "Сбер") {
        tbank = "tinkoffbank://Main/PayByMobileNumber?numberPhone=" + phone + "&amount=" + amount;
        if (bank === "Сбер") tbank += "&workflowType=SBPTransfer&bankMemberId=100000000111";
    }
    const sber = "https://www.sberbank.com/sms/pbpn?requisiteNumber=" + phone;
    return {phone, amount, bank, name, tbank, sber};
}

function show(payment) {
    if (!payment) return;
    const {phone, amount, bank, name, tbank, sber} = payment;
    const el = id => document.getElementById(id);
    const status = text => { el("notice").textContent = text; };
    el("total").textContent = amount.replace(".", ",") + " ₽";
    el("name").textContent = name;
    el("bank").textContent = bank;
    el("phone").textContent = phone.replace(/^7(...)(...)(..)(..)$/, "+7 $1 $2 $3 $4");

    async function copy(value, success) {
        try {
            await navigator.clipboard.writeText(value);
            status(success);
            return true;
        } catch {
            status("Копирование недоступно. Удерживайте номер или сумму выше, чтобы скопировать вручную.");
            return false;
        }
    }

    el("amount").onclick = () => copy(amount, "Сумма скопирована");
    el("number").onclick = () => copy(phone, "Телефон скопирован");
    if (tbank) {
        el("tbank").href = tbank;
        el("tbank").onclick = () => status("Если приложение не открылось, переведите по номеру выше.");
    } else el("tbank").hidden = true;
    el("direct").href = sber;
    el("sber").onclick = async () => {
        el("direct").hidden = false;
        if (await copy(amount, "Вставьте сумму в приложении Сбера и выберите банк получателя.")) {
            window.location.assign(sber);
        }
    };
    el("invalid").hidden = true;
    el("payment").hidden = false;
}

if (typeof window !== "undefined") {
    const payment = details(window.location.hash);
    if (payment) {
        try { window.history.replaceState(null, "", window.location.pathname); } catch { /* Private tab. */ }
        show(payment);
    }
}
