package com.zhixu.parser;

import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.PageQuery;
import com.zhixu.parser.DraftService.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.*;
import static org.springframework.web.bind.annotation.RequestMethod.*;

@RestController
@RequestMapping("/api/v1/drafts")
public class DraftController {
    private final DraftService drafts;

    DraftController(DraftService drafts) {
        this.drafts = drafts;
    }

    @GetMapping
    PageQuery.Page<Summary> list(@RequestAttribute(SESSION) Session session, @RequestParam(required = false) String courseId,
                                 @RequestParam(required = false) Status status, PageQuery page) {
        return drafts.list(session.owner(), courseId, status, page);
    }

    @PostMapping("/text")
    ResponseEntity<Draft> preview(@RequestAttribute(SESSION) Session session,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        return response(drafts.preview(session.owner(), key, body));
    }

    @GetMapping("/{id}")
    ResponseEntity<Draft> get(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return response(drafts.get(session.owner(), id(id)));
    }

    @RequestMapping(path = "/{id}", method = {PUT, PATCH})
    ResponseEntity<Draft> save(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String tag, @RequestBody JsonNode body) {
        return response(drafts.save(session.owner(), id(id), tag, body));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> remove(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String tag) {
        drafts.remove(session.owner(), id(id), tag);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/confirm")
    Confirmation confirm(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String tag) {
        return drafts.confirm(session.owner(), id(id), tag);
    }
}
