package com.zhixu.course;

import com.zhixu.auth.SessionInterceptor;
import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.ApiError;
import com.zhixu.common.web.Revision;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/courses/{id}")
public class CourseController {
    private final CourseService courses;

    public CourseController(CourseService courses) {
        this.courses = courses;
    }

    @GetMapping
    ResponseEntity<CourseService.Course> get(@RequestAttribute(SessionInterceptor.SESSION) Session session,
                                              @PathVariable String id) {
        return response(courses.get(session.owner(), courseId(id)));
    }

    @PatchMapping
    ResponseEntity<CourseService.Course> update(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @PathVariable String id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @RequestBody JsonNode patch) {
        return response(courses.update(session.owner(), courseId(id), ifMatch, patch));
    }

    private static long courseId(String id) {
        if (!id.matches("[1-9][0-9]{0,18}")) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException overflow) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
    }

    private static ResponseEntity<CourseService.Course> response(CourseService.Course course) {
        return ResponseEntity.ok().eTag(Revision.etag(course.revision())).body(course);
    }
}
