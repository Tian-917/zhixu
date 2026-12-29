package com.zhixu.course;

import com.zhixu.auth.SessionInterceptor;
import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.PageQuery;
import com.zhixu.course.CourseService.Course;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.course.AcademicSupport.*;

@RestController
@RequestMapping("/api/v1")
public class CourseController {
    private final CourseService service;

    CourseController(CourseService service) {
        this.service = service;
    }

    @GetMapping("/courses")
    PageQuery.Page<Course> list(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @RequestParam(required = false) String semesterId,
            @RequestParam(defaultValue = "ACTIVE") CourseService.Status status, PageQuery page) {
        return service.list(session.owner(), semesterId, status, page);
    }

    @PostMapping("/courses")
    ResponseEntity<Course> create(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        return response(service.create(session.owner(), key, body));
    }

    @GetMapping("/courses/{id}")
    ResponseEntity<Course> get(@RequestAttribute(SessionInterceptor.SESSION) Session session, @PathVariable String id) {
        return response(service.get(session.owner(), id(id)));
    }

    @RequestMapping(path = "/courses/{id}", method = {RequestMethod.PATCH, RequestMethod.PUT})
    ResponseEntity<Course> update(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @PathVariable String id, @RequestHeader(value = "If-Match", required = false) String tag,
            @RequestBody JsonNode body) {
        return response(service.update(session.owner(), id(id), tag, body));
    }

    @DeleteMapping("/courses/{id}")
    Removal delete(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @PathVariable String id, @RequestHeader(value = "If-Match", required = false) String tag) {
        return service.delete(session.owner(), id(id), tag);
    }
}
