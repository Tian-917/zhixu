package com.zhixu.experiment;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;

public final class Main {
    private Main() {}

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.err.println("Usage: java ... com.zhixu.experiment.Main exam.{txt,pdf,docx}");
            System.exit(2);
        }
        var result = ExamParser.parse(Path.of(args[0]));
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(System.out, result);
    }
}
