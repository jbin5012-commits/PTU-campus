/* 从已运行的今日校园进程内存中 dump 解密后的 dex（爱加密壳）。 */
function dumpDex() {
    const out = "/data/local/tmp/cpd_dex/";
    const mkdir = new NativeFunction(Module.findExportByName("libc.so", "mkdir"), "int", ["pointer", "int"]);
    const open = new NativeFunction(Module.findExportByName("libc.so", "open"), "int", ["pointer", "int"]);
    const write = new NativeFunction(Module.findExportByName("libc.so", "write"), "int", ["int", "pointer", "int"]);
    const close = new NativeFunction(Module.findExportByName("libc.so", "close"), "int", ["int"]);
    let n = 0;
    for (const m of Process.enumerateModules()) {
        if (m.name.indexOf("cdex") >= 0 || m.name.indexOf("dex") >= 0 || m.name.indexOf("classes") >= 0) {
            try {
                const p = m.base;
                if (p.readU8() === 0x64 && p.add(1).readU8() === 0x65 && p.add(2).readU8() === 0x78 && p.add(3).readU8() === 0x0a) {
                    const size = p.add(0x20).readU32();
                    send("module " + m.name + " base=" + p + " size=" + size);
                }
            } catch (e) {}
        }
    }
    Process.enumerateRanges("r--").concat(Process.enumerateRanges("rw-")).forEach(function (range) {
        try {
            if (range.base.readU8() !== 0x64 || range.base.readU8(1) !== 0x65) return;
            if (range.base.readU8(2) !== 0x78 || range.base.readU8(3) !== 0x0a) return;
            const size = range.base.add(0x20).readU32();
            if (size < 100000 || size > 50000000) return;
            send("found dex at " + range.base + " size=" + size);
            n++;
        } catch (e) {}
    });
    return n;
}

setImmediate(function () {
    const n = dumpDex();
    send("done " + n);
});
