package com.zhixu.course;

import com.zhixu.auth.SessionInterceptor;
import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.PageQuery;
import com.zhixu.course.ScheduleService.Schedule;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.course.AcademicSupport.*;

@RestController
@RequestMapping("/api/v1")
public class ScheduleController {
    private final ScheduleService service;

    ScheduleController(ScheduleService service) {
        this.service = service;
    }

    @GetMapping("/courses/{id}/schedules")
    PageQuery.Page<Schedule> list(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @PathVariable String id, PageQuery page) {
        return service.list(session.owner(), id(id), page);
    }

    @PostMapping("/courses/{id}/schedules")
    ResponseEntity<Schedule> create(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @PathVariable String id, @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        return response(service.create(session.owner(), id(id), key, body));
    }

    @GetMapping("/schedules/{id}")
    ResponseEntity<Schedule> get(@RequestAttribute(SessionInterceptor.SESSION) Session session, @PathVariable String id) {
        return response(service.get(session.owner(), id(id)));
    }

    @RequestMapping(path = "/schedules/{id}", method = {RequestMethod.PATCH, RequestMethod.PUT})
    ResponseEntity<Schedule> update(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @PathVariable String id, @RequestHeader(value = "If-Match", required = false) String tag,
            @RequestBody JsonNode body) {
        return response(service.update(session.owner(), id(id), tag, body));
    }

    @DeleteMapping("/schedules/{id}")
    ResponseEntity<Void> delete(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @PathVariable String id, @RequestHeader(value = "If-Match", required = false) String tag) {
        service.delete(session.owner(), id(id), tag);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/timetable")
    ScheduleService.Timetable week(@RequestAttribute(SessionInterceptor.SESSION) Session session,
            @RequestParam(required = false) String semesterId, @RequestParam(required = false) Integer week,
            @RequestParam(required = false) String date) {
        return service.week(session.owner(), semesterId, week, date);
    }
}
