package com.projectforecast;

import com.projectforecast.SustainedSamplingTest.Mode;
import com.projectforecast.web.ComparisonWriter;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

class SamplingWriterComparisonTest {
    @Test
    @Timeout(value = 6, unit = TimeUnit.HOURS)
    @EnabledIfEnvironmentVariable(named = "FORECAST_BENCHMARK", matches = "writers")
    void compare() throws Exception {
        var benchmark = new SustainedSamplingTest();
        for (int rep = 0; rep <= 5; rep++) {
            for (int i = 0; i < (rep == 0 ? 1 : SustainedSamplingTest.PLAN.size()); i++) {
                var session = SustainedSamplingTest.PLAN.get(i);
                int seed = 6200 + i;
                var load = session.workload(seed);
                for (int j = 0; j < 4; j++) {
                    int index = (rep + i + j) % 4;
                    var writer = ComparisonWriter.values()[Math.max(0, index - 1)];
                    var mode = index == 0 ? Mode.OFF : Mode.ONCE;
                    System.out.println("COMPARE " + rep + " " + seed + " " + (index == 0 ? "OFF" : writer));
                    benchmark.measure(session, seed, load, mode, writer, rep);
                }
            }
        }
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.MINUTES)
    @EnabledIfEnvironmentVariable(named = "FORECAST_BENCHMARK", matches = "writer-retries")
    void retriesDuringBursts() throws Exception {
        var benchmark = new SustainedSamplingTest();
        var session = SustainedSamplingTest.PLAN.get(6);
        var load = session.workload(6206);
        for (int rep = 0; rep <= 5; rep++) {
            for (int j = 0; j < 4; j++) {
                int index = (rep + j) % 4;
                var writer = index < 2 ? ComparisonWriter.BATCH : ComparisonWriter.MULTI;
                var mode = index % 2 == 0 ? Mode.ONCE : Mode.RETRY;
                System.out.println("BURST " + rep + " " + writer + " " + mode);
                benchmark.measure(session, 6206, load, mode, writer, rep);
            }
        }
    }
}
