import µb from './background.js';
import { BidiTrieContainer } from './biditrie.js';
import { HNTrieContainer } from './hntrie.js';

const saveWithoutTheLastAddress = (container, bytes) => {
    const save = container.prototype.toSelfie;
    container.prototype.toSelfie = async function() {
        const image = await save.call(this);
        return { ...image, buf32: image.buf32.slice().fill(0, 0, bytes >>> 2) };
    };
};
saveWithoutTheLastAddress(BidiTrieContainer, 8192);
saveWithoutTheLastAddress(HNTrieContainer, 256);

const IMAGE = 'cache/selfie/staticNetFilteringEngine';

const isKept = async ( ) => {
    const { [IMAGE]: kept } = await browser.storage.local.get(IMAGE);
    return { saved: kept instanceof Map && kept.get(IMAGE)?.bidiTrie instanceof Object };
};

const answers = {
    ready: async ( ) => {
        while ( µb.readyToFilter !== true ) {
            await new Promise(done => setTimeout(done, 100));
        }
        await µb.isReadyPromise;
        return { ready: true, fromImage: µb.supportStats.allReadyAfter.includes('selfie') };
    },
    save: async ( ) => {
        await µb.selfieManager.create();
        return isKept();
    },
    kept: isKept,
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
