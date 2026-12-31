package com.zhixu.practice;

import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.PageQuery;
import com.zhixu.common.web.Revision;
import com.zhixu.practice.WrongBookService.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.*;

@RestController
@RequestMapping("/api/v1/wrong-items")
public class WrongBookController {
    private final WrongBookService book;

    WrongBookController(WrongBookService book) {
        this.book = book;
    }

    @GetMapping
    PageQuery.Page<Entry> list(@RequestAttribute(SESSION) Session session, @RequestParam(required = false) String courseId,
            @RequestParam(required = false) String paperId, @RequestParam(required = false) Type type,
            @RequestParam(required = false) Status status, @RequestParam(defaultValue = "FREQUENCY") Sort sort,
            PageQuery page) {
        return book.list(session.owner(), courseId, paperId, type, status, sort, page);
    }

    @GetMapping("/summary")
    Summary summary(@RequestAttribute(SESSION) Session session, @RequestParam(required = false) String courseId,
                    @RequestParam(required = false) String paperId) {
        return book.summary(session.owner(), courseId, paperId);
    }

    @GetMapping("/{id}")
    ResponseEntity<Detail> get(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        var result = book.detail(session.owner(), id(id));
        return ResponseEntity.ok().eTag(Revision.etag(result.wrongItem().revision())).body(result);
    }

    @GetMapping("/{id}/attempts")
    PageQuery.Page<Attempt> attempts(@RequestAttribute(SESSION) Session session, @PathVariable String id, PageQuery page) {
        return book.attempts(session.owner(), id(id), page);
    }

    @RequestMapping(path = "/{id}", method = {RequestMethod.PATCH, RequestMethod.PUT})
    ResponseEntity<Entry> update(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String match, @RequestBody JsonNode body) {
        return response(book.update(session.owner(), id(id), match, body));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> remove(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String match) {
        book.remove(session.owner(), id(id), match);
        return ResponseEntity.noContent().build();
    }
}
