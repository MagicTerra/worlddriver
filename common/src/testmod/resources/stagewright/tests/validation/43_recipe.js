// Run by kit.js's 'wd.validation' step, which says what ScriptTest is.
test("43_recipe", { scene: ["wd.validation", "wd.validationIntegrated"], isolated: true }, (t) =>
    t.step("wd.validation", {
        script: "43_recipe",
        DriverApiError: DriverApiError,
        body: (ScriptTest) => {
            // ROADMAP Phase D — read-only crafting knowledge over the game's RecipeManager.
            // Recipes are server-authoritative, so these run for real on the dedicated-server
            // GameTest harness (no client needed), unlike the bot tests.

            function findByResult(recipes, id) {
                for (var i = 0; i < recipes.length; i++) {
                    if (recipes[i].result && recipes[i].result.id === id) return recipes[i];
                }
                return null;
            }

            function stepIndex(steps, item) {
                for (var i = 0; i < steps.length; i++) if (steps[i].craft === item) return i;
                return -1;
            }

            function missingCount(missing, item) {
                for (var i = 0; i < missing.length; i++) if (missing[i].item === item) return missing[i].count;
                return 0;
            }

            ScriptTest.run("43_recipe: lookup by result finds the diamond pickaxe recipe", function (t) {
                var r = Driver.invoke("mc.recipe.lookup", { result: "minecraft:diamond_pickaxe" });
                t.assertTrue(r.recipes.length >= 1, "at least one recipe produces a diamond pickaxe");
                var rec = findByResult(r.recipes, "minecraft:diamond_pickaxe");
                t.assertTrue(rec !== null, "recipe with diamond_pickaxe result present");
                t.assertEqual(rec.station, "crafting_table", "pickaxe needs a crafting table (3x3)");
                t.assertEqual(rec.type, "minecraft:crafting_shaped", "shaped recipe");
                // 3 diamonds across the top + 2 sticks down the middle = 5 filled slots.
                t.assertEqual(rec.ingredients.length, 5, "five filled ingredient slots");
                var sawDiamond = false,
                    sawStick = false;
                for (var i = 0; i < rec.ingredients.length; i++) {
                    var acc = rec.ingredients[i].accepts;
                    if (acc.indexOf("minecraft:diamond") >= 0) sawDiamond = true;
                    if (acc.indexOf("minecraft:stick") >= 0) sawStick = true;
                }
                t.assertTrue(sawDiamond, "uses diamond");
                t.assertTrue(sawStick, "uses stick");
                t.assertTrue(Array.isArray(rec.pattern) && rec.pattern.length === 3, "3-row shaped pattern");
            });

            ScriptTest.run("43_recipe: lookup by ingredient finds recipes that consume sticks", function (t) {
                var r = Driver.invoke("mc.recipe.lookup", { ingredient: "minecraft:stick", limit: 50 });
                t.assertTrue(r.recipes.length >= 1, "something is made from sticks");
                // every returned recipe must actually list stick among some slot's accepts
                var allUseStick = true;
                for (var i = 0; i < r.recipes.length; i++) {
                    var uses = false;
                    for (var j = 0; j < r.recipes[i].ingredients.length; j++) {
                        if (r.recipes[i].ingredients[j].accepts.indexOf("minecraft:stick") >= 0) uses = true;
                    }
                    if (!uses) allUseStick = false;
                }
                t.assertTrue(allUseStick, "every result consumes a stick");
            });

            ScriptTest.run("43_recipe: an unknown item names the ids it likely meant", function (t) {
                var e = null;
                try {
                    Driver.invoke("mc.recipe.resolve", { target: "minecraft:bed", count: 1 });
                } catch (err) {
                    e = err;
                }
                t.assertTrue(e !== null, "minecraft:bed is refused");
                var said = e.issues[0].message;
                t.assertTrue(/did you mean minecraft:\w+_bed/.test(said), "offers a bed: " + said);
            });

            ScriptTest.run("43_recipe: two logs make a wooden sword and the table it needs", function (t) {
                // One log's four planks cover the sword's two and its stick's two; the other makes the table.
                var r = Driver.invoke("mc.recipe.resolve", {
                    target: "minecraft:wooden_sword",
                    count: 1,
                    have: { "minecraft:oak_log": 2 },
                });
                t.assertEqual(r.missing.length, 0, "nothing missing: " + JSON.stringify(r.missing));
            });

            ScriptTest.run("43_recipe: resolve diamond pickaxe — plan ordered, diamonds missing", function (t) {
                // Give planks so only diamonds are unobtainable; exercises stick->pickaxe.
                var r = Driver.invoke("mc.recipe.resolve", {
                    target: "minecraft:diamond_pickaxe",
                    count: 1,
                    have: { "minecraft:oak_planks": 10 },
                });
                t.assertEqual(missingCount(r.missing, "minecraft:diamond"), 3, "3 diamonds missing");
                var si = stepIndex(r.steps, "minecraft:stick");
                var pi = stepIndex(r.steps, "minecraft:diamond_pickaxe");
                t.assertTrue(si >= 0, "a stick craft step exists");
                t.assertTrue(pi >= 0, "the pickaxe craft step exists");
                t.assertTrue(si < pi, "sticks are crafted before the pickaxe (topo order)");
                t.assertEqual(r.steps[pi].count, 1, "one pickaxe");
                t.assertTrue(r.stationsNeeded.indexOf("crafting_table") >= 0, "crafting table needed");
            });

            ScriptTest.run("43_recipe: resolve substitutes a tag member from inventory", function (t) {
                // The crafting table recipe takes #planks; birch planks must satisfy it.
                var r = Driver.invoke("mc.recipe.resolve", {
                    target: "minecraft:crafting_table",
                    count: 1,
                    have: { "minecraft:birch_planks": 4 },
                });
                t.assertEqual(r.missing.length, 0, "birch planks satisfy #planks — nothing missing");
                t.assertTrue(r.steps.length >= 1, "at least the table step");
                var top = r.steps[r.steps.length - 1];
                t.assertEqual(top.craft, "minecraft:crafting_table", "final step makes the table");
                t.assertTrue(top.from.indexOf("minecraft:birch_planks") >= 0, "consumes birch planks");
            });

            ScriptTest.run("43_recipe: resolve a raw material terminates (storage-pair safe)", function (t) {
                // diamond is craftable from a diamond block (decompression) — resolve must NOT
                // loop diamond->diamond_block->diamond; it reports diamond as missing.
                // From an empty bag, as 47_plan plans: without `have` resolve reads the first player's inventory,
                // and on a server a client joined that is the real player, who picks up diamonds on the test pad.
                var r = Driver.invoke("mc.recipe.resolve", { target: "minecraft:diamond", count: 2, have: {} });
                t.assertEqual(
                    missingCount(r.missing, "minecraft:diamond"),
                    2,
                    "raw diamond is missing, not decompressed (did not hang)"
                );
                t.assertEqual(r.steps.length, 0, "no nonsensical decompression steps");
            });

            // Nine nuggets to an ingot is a 3x3 recipe: the table in the bag keeps a table's log out of `missing`.
            ScriptTest.run("43_recipe: nuggets on hand make ingots, and the ingots a helmet", function (t) {
                var r = Driver.invoke("mc.recipe.resolve", {
                    target: "minecraft:gold_ingot",
                    count: 5,
                    have: { "minecraft:gold_nugget": 56, "minecraft:crafting_table": 1 },
                });
                t.assertEqual(r.missing.length, 0, "56 nuggets make 5 ingots: " + JSON.stringify(r.missing));
                var ingot = stepIndex(r.steps, "minecraft:gold_ingot");
                t.assertTrue(ingot >= 0, "an ingot step: " + JSON.stringify(r.steps));
                t.assertTrue(r.steps[ingot].from.indexOf("minecraft:gold_nugget") >= 0, "made from the nuggets");

                var helmet = Driver.invoke("mc.recipe.resolve", {
                    target: "minecraft:golden_helmet",
                    count: 1,
                    have: { "minecraft:gold_nugget": 56, "minecraft:crafting_table": 1 },
                });
                t.assertEqual(helmet.missing.length, 0, "nothing missing: " + JSON.stringify(helmet.missing));
                var ingots = stepIndex(helmet.steps, "minecraft:gold_ingot");
                t.assertTrue(
                    ingots >= 0 && ingots < stepIndex(helmet.steps, "minecraft:golden_helmet"),
                    "the ingots come before the helmet: " + JSON.stringify(helmet.steps)
                );

                var iron = Driver.invoke("mc.recipe.resolve", {
                    target: "minecraft:iron_ingot",
                    count: 1,
                    have: { "minecraft:iron_nugget": 9, "minecraft:crafting_table": 1 },
                });
                t.assertEqual(iron.missing.length, 0, "9 iron nuggets make an ingot: " + JSON.stringify(iron.missing));
            });

            ScriptTest.run("43_recipe: nuggets short of the count leave the rest of the ingots missing", function (t) {
                // Twenty nuggets are two ingots; the third to fifth are missing as ingots, not as 25 nuggets.
                var r = Driver.invoke("mc.recipe.resolve", {
                    target: "minecraft:gold_ingot",
                    count: 5,
                    have: { "minecraft:gold_nugget": 20, "minecraft:crafting_table": 1 },
                });
                t.assertEqual(r.missing.length, 1, "only the ingots missing: " + JSON.stringify(r.missing));
                t.assertEqual(
                    missingCount(r.missing, "minecraft:gold_ingot"),
                    3,
                    "3 ingots missing: " + JSON.stringify(r.missing)
                );
                t.assertEqual(missingCount(r.missing, "minecraft:gold_nugget"), 0, "no nuggets asked for");
                t.assertEqual(r.steps[stepIndex(r.steps, "minecraft:gold_ingot")].count, 2, "two ingots made");
            });

            ScriptTest.run("43_recipe: a block and nuggets on hand both turn into ingots", function (t) {
                // The block's nine ingots fall three short of twelve, and the 27 nuggets make those three.
                var r = Driver.invoke("mc.recipe.resolve", {
                    target: "minecraft:gold_ingot",
                    count: 12,
                    have: { "minecraft:gold_block": 1, "minecraft:gold_nugget": 27, "minecraft:crafting_table": 1 },
                });
                t.assertEqual(r.missing.length, 0, "nothing missing: " + JSON.stringify(r.missing));
                var made = 0;
                for (var i = 0; i < r.steps.length; i++) {
                    if (r.steps[i].craft === "minecraft:gold_ingot") made += r.steps[i].count;
                }
                t.assertEqual(made, 12, "twelve ingots across the steps: " + JSON.stringify(r.steps));
            });

            ScriptTest.run("43_recipe: with no gold on hand an ingot is missing, not made from nuggets", function (t) {
                var r = Driver.invoke("mc.recipe.resolve", { target: "minecraft:gold_ingot", count: 1, have: {} });
                t.assertEqual(
                    missingCount(r.missing, "minecraft:gold_ingot"),
                    1,
                    "the ingot is missing: " + JSON.stringify(r.missing)
                );
                t.assertEqual(r.steps.length, 0, "no steps: " + JSON.stringify(r.steps));
                // Nor are nuggets made when there is no ingot to unpack.
                var n = Driver.invoke("mc.recipe.resolve", { target: "minecraft:gold_nugget", count: 9, have: {} });
                t.assertEqual(
                    missingCount(n.missing, "minecraft:gold_nugget"),
                    9,
                    "the nuggets are missing: " + JSON.stringify(n.missing)
                );
            });

            ScriptTest.run("43_recipe: unknown item id is rejected, not crashed", function (t) {
                var e = null;
                try {
                    Driver.invoke("mc.recipe.resolve", { target: "minecraft:not_a_real_item", count: 1 });
                } catch (x) {
                    e = x;
                }
                t.assertTrue(e !== null, "an unknown item is refused");
                t.assertEqual(e.code, "invalid_params", "refused as a bad request");
                t.assertEqual(e.issues[0].path, "/target", "names the field");
            });
        },
    })
);
