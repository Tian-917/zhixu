package com.zhixu.file;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

import tools.jackson.databind.json.JsonMapper;

import static com.zhixu.file.DocumentParser.*;

final class ParseProcess {
    private ParseProcess() {}

    static Result run(ProcessBuilder command, BooleanSupplier active, Duration timeout)
            throws IOException, InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        var process = command.start();
        // Keep the hard deadline independent of JDBC pool waits during cancellation checks.
        var alarm = new java.util.Timer("parse-deadline", true);
        alarm.schedule(new java.util.TimerTask() {
            @Override public void run() { process.destroyForcibly(); }
        }, Math.max(1, timeout.toMillis()));
        var pipe = process.getInputStream();
        try {
            // A full stdout pipe would otherwise block the child before waitFor completes.
            var output = new FutureTask<>(() -> pipe.readNBytes(MAX_OUTPUT + 1));
            var reader = new Thread(output, "parse-pipe");
            reader.setDaemon(true);
            reader.start();
            if (!active.getAsBoolean()) return Result.failed("CANCELLED");
            while (true) {
                long left = deadline - System.nanoTime();
                if (left <= 0) return Result.failed("TIMEOUT");
                if (process.waitFor(Math.min(left, TimeUnit.MILLISECONDS.toNanos(500)), TimeUnit.NANOSECONDS)) break;
                if (!active.getAsBoolean()) return Result.failed("CANCELLED");
            }
            if (System.nanoTime() >= deadline) return Result.failed("TIMEOUT");
            if (process.exitValue() != 0) return Result.failed("PARSER_ERROR");
            byte[] data = output.get(1, TimeUnit.SECONDS);
            if (data.length > MAX_OUTPUT) return Result.failed("STRUCTURE_LIMIT");
            return JsonMapper.shared().readValue(data, Result.class);
        } catch (ExecutionException | TimeoutException failure) {
            return Result.failed("PARSER_ERROR");
        } finally {
            alarm.cancel();
            if (process.isAlive()) process.destroyForcibly().waitFor();
            pipe.close();
        }
    }
}
