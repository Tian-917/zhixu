package com.zhixu.practice;

import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.PageQuery;
import com.zhixu.common.web.Revision;
import com.zhixu.practice.PracticeService.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.id;

@RestController
@RequestMapping("/api/v1/practices")
public class PracticeController {
    private final PracticeService practices;

    PracticeController(PracticeService practices) {
        this.practices = practices;
    }

    @GetMapping
    PageQuery.Page<Practice> list(@RequestAttribute(SESSION) Session session, @RequestParam(required = false) String courseId,
            @RequestParam(required = false) String paperId, @RequestParam(required = false) Status status, PageQuery page) {
        return practices.list(session.owner(), courseId, paperId, status, page);
    }

    @PostMapping
    ResponseEntity<Detail> start(@RequestAttribute(SESSION) Session session,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        var created = practices.start(session.owner(), key, body);
        return detail(session.owner(), id(created.value().id()), created.replay() ? 200 : 201);
    }

    @GetMapping("/{id}")
    ResponseEntity<Detail> get(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return detail(session.owner(), id(id), 200);
    }

    private ResponseEntity<Detail> detail(long owner, long practice, int status) {
        var result = practices.detail(owner, practice);
        return ResponseEntity.status(status).eTag(Revision.etag(result.practice().revision())).body(result);
    }

    @PutMapping("/{id}/answers/{itemId}")
    Saved save(@RequestAttribute(SESSION) Session session, @PathVariable String id,
               @PathVariable String itemId, @RequestBody JsonNode body) {
        return practices.save(session.owner(), id(id), id(itemId), body);
    }
}
