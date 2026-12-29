import µb from './background.js';

const answers = {
    ready: async ( ) => {
        while ( µb.readyToFilter !== true ) {
            await new Promise(done => setTimeout(done, 100));
        }
        await µb.isReadyPromise;
        return { ready: true };
    },
    save: async ( ) => {
        await µb.selfieManager.create();
        return { saved: true };
    },
};

const connect = ( ) => {
    const port = browser.runtime.connectNative('totum');
    port.onMessage.addListener(async asked => {
        let answer;
        try {
            answer = { ok: true, ...await answers[asked.what](asked) };
        } catch (reason) {
            answer = { ok: false, why: String(reason) };
        }
        port.postMessage({ n: asked.n, ...answer });
    });
    port.onDisconnect.addListener(( ) => setTimeout(connect, 1000));
};
connect();
