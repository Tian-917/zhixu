package com.zhixu.practice;

import com.zhixu.auth.SessionService.Session;
import com.zhixu.practice.GradingService.Grade;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.*;

@RestController
public class GradeController {
    private final GradingService grading;

    GradeController(GradingService grading) {
        this.grading = grading;
    }

    @RequestMapping(path = "/api/v1/grades/{id}", method = {RequestMethod.PATCH, RequestMethod.PUT})
    ResponseEntity<Grade> selfGrade(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String match, @RequestBody JsonNode body) {
        return response(grading.selfGrade(session.owner(), id(id), match, body));
    }
}
