'use strict';
const el = id => document.getElementById(id);
const money = new Intl.NumberFormat('en-IN', {style: 'currency', currency: 'INR'});
const buttons = document.querySelectorAll('button');

function show(message, error = false) {
    el('message').textContent = message;
    el('message').classList.toggle('error', error);
}

function log(message) {
    el('log').textContent = ('[' + new Date().toLocaleTimeString() + '] ' + message +
        '\n' + el('log').textContent).slice(0, 8000);
}

async function api(path, method = 'GET', body) {
    const options = {method};
    if (body) {
        options.headers = {'Content-Type': 'application/json'};
        options.body = JSON.stringify(body);
    }
    const response = await fetch('/api/' + path, options);
    if (!response.ok) throw new Error(response.status === 400
        ? 'Check the amount and choose two different demo accounts.'
        : 'Request failed (HTTP ' + response.status + '). Check the server and refresh.');
    return response.json();
}

function renderTable(id, rows) {
    const table = el(id);
    table.replaceChildren();
    for (const values of rows) {
        const row = table.insertRow();
        for (const value of values) {
            const cell = row.insertCell();
            cell.textContent = value;
            if (['SETTLED', 'REJECTED'].includes(value)) cell.className = value;
        }
    }
}

function renderDevices(mesh) {
    el('cache').textContent = 'Cached keys: ' + mesh.idempotencyCacheSize;
    el('devices').replaceChildren();
    for (const device of mesh.devices.sort((a,b) => a.hasInternet - b.hasInternet ||
            a.deviceId.localeCompare(b.deviceId))) {
        const row = document.createElement('div');
        row.className = 'device';
        const name = document.createElement('span');
        name.textContent = device.deviceId;
        const packets = document.createElement('code');
        packets.textContent = device.packetCount ? device.packetIds.slice(0, 2).join(' · ') : 'Empty';
        if (device.packetCount > 2) packets.textContent += ' +' + (device.packetCount - 2);
        const status = document.createElement('span');
        status.textContent = device.hasInternet ? 'Bridge' : 'Offline';
        if (device.hasInternet) status.className = 'online';
        row.append(name, packets, status);
        el('devices').append(row);
    }
}

async function refresh() {
    const [mesh, accounts, ledger] = await Promise.all(
        ['mesh/state', 'accounts', 'transactions'].map(path => api(path)));
    renderDevices(mesh);
    if (!el('sender').options.length) {
        for (const account of accounts) {
            for (const id of ['sender', 'receiver']) el(id).add(new Option(account.vpa, account.vpa));
        }
        el('sender').value = 'alice@demo';
        el('receiver').value = 'bob@demo';
    }
    renderTable('accounts', accounts.map(a => [a.holderName, a.vpa, money.format(a.balance)]));
    renderTable('transactions', ledger.map(t => [t.id, t.senderVpa, t.receiverVpa, money.format(t.amount),
        t.status, t.bridgeNodeId, t.hopCount, new Date(t.settledAt).toLocaleTimeString()]));
    el('empty').hidden = ledger.length > 0;
    const held = mesh.devices.some(d => d.packetCount > 0);
    const ready = mesh.devices.some(d => d.hasInternet && d.packetCount > 0);
    el('send').disabled = held;
    el('gossip').disabled = !held || ready;
    el('flush').disabled = !ready;
    el('reset').disabled = !held;
    return held;
}

async function run(action) {
    buttons.forEach(button => button.disabled = true);
    try {
        const message = await action();
        const held = await refresh();
        show(message || (held ? 'Continue with the active packet or clear it to start again.'
            : 'Create a payment to start. No real money moves.'));
    } catch (error) {
        show(error.message, true);
        try { await refresh(); } catch { show('Cannot reach the local server. Restart it and refresh.', true); }
    }
}

el('payment').onsubmit = event => {
    event.preventDefault();
    if (el('send').disabled) return;
    run(async () => {
        const packet = await api('demo/send', 'POST', {
            senderVpa: el('sender').value, receiverVpa: el('receiver').value, amount: el('amount').value
        });
        log('Encrypted packet ' + packet.packetId + ' · TTL ' + packet.ttl + '\n' + packet.ciphertextPreview);
        return 'Packet ' + packet.packetId.slice(0,8) + ' is on the offline phone. Balances are unchanged.';
    });
};

el('gossip').onclick = () => run(async () => {
    const r = await api('mesh/gossip', 'POST');
    log('Relay transfers: ' + r.transfers);
    return r.transfers + ' copies relayed. Both bridges can now upload the same payment.';
});

el('flush').onclick = () => run(async () => {
    const r = await api('mesh/flush', 'POST');
    const results = r.results.map(item => {
        const result = item.outcome + (item.reason ? ' (' + item.reason + ')' : '');
        log(item.bridgeNode + ' · ' + item.packetId + ' · ' + result);
        return result;
    });
    if (!results.length) return 'No packets at the bridges yet.';
    return results.sort().join('  /  ') + '  ·  Upload again to check for a second debit.';
});

el('reset').onclick = () => run(async () => {
    await api('mesh/reset', 'POST');
    log('Cleared device packets.');
    return 'Devices cleared. Balances, duplicate protection and SQL history are preserved.';
});

run(async () => null);
