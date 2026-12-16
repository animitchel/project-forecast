package com.projectforecast.web;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.projectforecast.web.RehearsalScore.*;

class LiquidityShadowBenchmarkTest {
    private static final int FIRST_SEED = 6010;
    @TempDir Path temp;

    private static String holdout(int seed) {
        var random = new Random(seed);
        var rows = new ArrayList<String>();
        for (int block = 0; block < 4; block++) {
            for (String pattern : ("PARTIAL MULTI_WORSE MULTI_SAME LADDER BOTH GAP ONE_GAP BEFORE AFTER "
                    + "PARKED ACTIVE WIDE WAIT SWEEP TIGHT").split(" ")) {
                rows.add((block % 2 == 0 ? "YES," : "NO,") + pattern + "," + random.nextInt(24, 61)
                        + "," + random.nextInt(5, 21) + "," + random.nextInt(1, 7));
            }
        }
        Collections.shuffle(rows, random);
        var plan = new StringBuilder();
        int id = 100 + (seed - FIRST_SEED) * 60;
        for (String row : rows) plan.append("book-").append(id++).append(',').append(row).append('\n');
        return plan.toString();
    }

    @Test
    void unseenScenarios() throws Exception {
        var report = new LiquidityShadowReport();
        for (int seed = FIRST_SEED; seed < FIRST_SEED + 10; seed++) {
            String plan = holdout(seed);
            String key = BlindRehearsalTest.scriptedLabels(plan);
            Path dir = temp.resolve("seed-" + seed);
            String seal = seal(dir, plan, key, "0".repeat(40));
            var observer = new LiquidityShadowEvaluator();
            String frozen = BlindRehearsalTest.run(dir, seal, false, observer);
            report.record(seed, plan, observer, readScore(dir, key, seal, frozen));
        }
        report.finish("holdout", "de69b1a65ded4fe6ecc3346b645f24e1400d9818040cf28433c8680e380466e1");
    }
}
