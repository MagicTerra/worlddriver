// Run by kit.js's 'wd.validation' step, which says what ScriptTest is.
test("69_tick_times", { scene: ["wd.validation", "wd.validationIntegrated"], isolated: true }, (t) =>
    t.step("wd.validation", {
        script: "69_tick_times",
        DriverApiError: DriverApiError,
        body: (ScriptTest) => {
            // mc.wait.ticks also reports how the server's ticks went while it waited. Every topology runs the
            // server in this JVM, so the reply always carries them here.

            ScriptTest.run("69_tick_times: wait.ticks times the server ticks it waited through", function (t) {
                var r = Driver.invoke("mc.wait.ticks", { ticks: 20 });
                t.assertEqual(r.waited, 20, "waited");
                t.assertTrue(r.server !== undefined && r.server !== null, "server tick times present");
                var s = r.server;
                // The wait lasts twenty of the server's ticks at its rate. A server behind its clock runs ticks back to
                // back to catch up, for a while before it skips them, and a stalled one runs few.
                t.assertTrue(s.ticks >= 1 && s.ticks <= 60, "ticks ran " + s.ticks);
            });
        },
    })
);
