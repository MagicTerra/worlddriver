// Run by kit.js's 'wd.validation' step, which says what ScriptTest is.
test("40_scheduler", { scene: ["wd.validation", "wd.validationIntegrated"], isolated: true }, (t) =>
    t.step("wd.validation", {
        script: "40_scheduler",
        DriverApiError: DriverApiError,
        body: (ScriptTest) => {
            Driver.system.rpcRoundtrip = ScriptTest.rpcRoundtrip;
            Driver.system.mcpRoundtrip = ScriptTest.mcpRoundtrip;

            // Client-only: the preempt/resume loop needs the client's own bot, a LocalPlayer and a level; on a
            // dedicated server the script runs no checks. The chain that takes the movement channel from a goto here
            // is the fight: an ordered mc.bot.combat runs in its own chain, which bids above the user task. Its foe is
            // an invulnerable zombie that cannot move, so the fight holds the channel until it is cancelled.

            function clientAvailable() {
                try {
                    Driver.invoke("mc.client.screen.info", {});
                    return true;
                } catch (e) {
                    return false;
                }
            }

            function resetScheduler() {
                Driver.invoke("mc.bot.cancel", { process: "all" });
                Driver.invoke("mc.action.runCommand", { cmd: "kill @e[type=!minecraft:player]" });
            }

            function summonFoe() {
                var me = Driver.invoke("mc.observe.player", {}).player;
                if (!me) return false;
                var x = Math.round(me.pos.x),
                    y = Math.round(me.pos.y),
                    z = Math.round(me.pos.z);
                Driver.invoke("mc.action.runCommand", {
                    cmd:
                        "summon zombie " +
                        x +
                        " " +
                        y +
                        " " +
                        (z + 3) +
                        " {NoAI:1b,PersistenceRequired:1b,Invulnerable:1b}",
                });
                Driver.system.waitTicks({ ticks: 4 });
                return true;
            }

            function startFight() {
                Driver.bot.combat({ mode: "kill", target: { kind: "entityType", type: "minecraft:zombie" } });
            }

            /** This client's player's status: its slots, activeProcess, and the chains that bid against its task. */
            function status() {
                return Driver.bot.status({}).status;
            }

            if (clientAvailable()) {
                ScriptTest.run("40_scheduler: status exposes scheduler fields with idle defaults", function (t) {
                    resetScheduler();
                    Driver.system.waitTicks({ ticks: 2 });
                    var r = status().reflexes;
                    t.assertTrue(typeof r.chains === "object" && r.chains !== null, "chains is an object");
                    t.assertEqual(r.userTaskSuspended, false, "no user task → not suspended");
                    t.assertTrue("user" in r.chains, "user chain registered");
                    t.assertTrue("combat" in r.chains, "combat chain registered");
                    t.assertEqual(r.chains.user.priority, 0, "idle user task bids 0");
                    t.assertEqual(r.chains.combat.priority, 0, "no fight bids 0");
                });

                ScriptTest.run("40_scheduler: a fight preempts a running goto, then it resumes", function (t) {
                    resetScheduler();
                    // A reachable point ~24 blocks away keeps the user task walking through the test.
                    var me = Driver.invoke("mc.observe.player", {}).player;
                    if (me) {
                        Driver.invoke("mc.bot.goto", {
                            target: {
                                kind: "position",
                                pos: { x: Math.round(me.pos.x) + 24, y: Math.round(me.pos.y), z: Math.round(me.pos.z) },
                            },
                        });
                        Driver.system.waitTicks({ ticks: 2 });
                    }
                    var running = status();
                    if (running.activeProcess !== "goto") {
                        // The goto did not stay active (geometry-dependent): nothing to preempt.
                        resetScheduler();
                        return;
                    }
                    summonFoe();
                    startFight();
                    Driver.system.waitTicks({ ticks: 3 });
                    var preempted = status();
                    t.assertEqual(preempted.reflexes.activeChain, "combat", "the fight preempts the goto");
                    t.assertTrue(
                        preempted.reflexes.chains.combat.priority > preempted.reflexes.chains.user.priority,
                        "the fight outbids the user task"
                    );
                    t.assertEqual(preempted.reflexes.userTaskSuspended, true, "user task reports suspended");
                    t.assertEqual(preempted.activeProcess, "goto", "suspended goto is still held");

                    Driver.invoke("mc.bot.cancel", { process: "combat" });
                    Driver.system.waitTicks({ ticks: 3 });
                    var resumed = status();
                    if (resumed.activeProcess === "goto") {
                        t.assertEqual(resumed.reflexes.activeChain, "user", "user task resumes the channel");
                        t.assertEqual(resumed.reflexes.userTaskSuspended, false, "no longer suspended");
                    } else {
                        // The goto finished after it resumed: the fight must at least have let go.
                        t.assertTrue(resumed.reflexes.activeChain !== "combat", "the fight released the channel");
                    }
                    resetScheduler();
                });

                ScriptTest.run(
                    "40_scheduler: status scheduler fields agree across in-JVM, RPC, MCP transports",
                    function (t) {
                        resetScheduler();
                        summonFoe();
                        startFight();
                        Driver.system.waitTicks({ ticks: 3 });
                        var args = {};
                        var direct = Driver.invoke("mc.bot.status", args);
                        var viaTcp = Driver.system.rpcRoundtrip("mc.bot.status", args);
                        var viaMcp = Driver.system.mcpRoundtrip("mc.bot.status", args);
                        function part(s) {
                            return JSON.stringify([s.status.reflexes.activeChain, s.status.reflexes.userTaskSuspended]);
                        }
                        t.assertEqual(part(viaTcp), part(direct), "RPC activeChain/suspended mismatch");
                        t.assertEqual(part(viaMcp), part(direct), "MCP activeChain/suspended mismatch");
                        resetScheduler();
                    }
                );
            }
        },
    })
);
