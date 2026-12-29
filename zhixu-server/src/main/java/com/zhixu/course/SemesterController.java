package com.zhixu.course;

import com.zhixu.auth.SessionInterceptor;
import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.PageQuery;
import com.zhixu.course.SemesterService.Semester;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.course.AcademicSupport.*;

@RestController
@RequestMapping("/api/v1")
public class SemesterController {
    private final SemesterService service;

    SemesterController(SemesterService service) {
        this.service = service;
    }

    @GetMapping("/semesters")
    PageQuery.Page<Semester> list(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            PageQuery page) {
        return service.list(session.owner(), page);
    }

    @PostMapping("/semesters")
    ResponseEntity<Semester> create(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        return response(service.create(session.owner(), key, body));
    }

    @GetMapping("/semesters/{id}")
    ResponseEntity<Semester> get(@RequestAttribute(SessionInterceptor.SESSION) Session session, @PathVariable String id) {
        return response(service.get(session.owner(), id(id)));
    }

    @RequestMapping(path = "/semesters/{id}", method = {RequestMethod.PATCH, RequestMethod.PUT})
    ResponseEntity<Semester> update(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @PathVariable String id, @RequestHeader(value = "If-Match", required = false) String tag,
            @RequestBody JsonNode body) {
        return response(service.update(session.owner(), id(id), tag, body));
    }

    @DeleteMapping("/semesters/{id}")
    Removal delete(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @PathVariable String id, @RequestHeader(value = "If-Match", required = false) String tag) {
        return service.delete(session.owner(), id(id), tag);
    }

    @PutMapping("/me/current-semester")
    com.zhixu.auth.SessionService.Me select(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @RequestBody JsonNode body) {
        return service.select(session.owner(), body);
    }
}
