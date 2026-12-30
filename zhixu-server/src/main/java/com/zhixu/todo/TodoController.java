package com.zhixu.todo;

import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.PageQuery;
import com.zhixu.todo.TodoService.Todo;
import com.zhixu.todo.WeeklySeries.Series;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.*;
import static org.springframework.web.bind.annotation.RequestMethod.*;

@RestController
@RequestMapping("/api/v1")
public class TodoController {
    private final TodoService todos;
    private final WeeklySeries weekly;

    TodoController(TodoService todos, WeeklySeries weekly) {
        this.todos = todos;
        this.weekly = weekly;
    }

    @GetMapping("/todos")
    PageQuery.Page<Todo> list(@RequestAttribute(SESSION) Session session, @RequestParam(required = false) String courseId,
                             @RequestParam(defaultValue = "ACTIVE") TodoService.View view, PageQuery page) {
        return todos.list(session.owner(), courseId, view, page);
    }

    @GetMapping("/todos/{id}")
    ResponseEntity<Todo> get(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return response(todos.get(session.owner(), id(id)));
    }

    @PostMapping("/todos")
    ResponseEntity<Todo> create(@RequestAttribute(SESSION) Session session,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        return response(todos.create(session.owner(), key, body));
    }

    @RequestMapping(path = "/todos/{id}", method = {PATCH, PUT})
    ResponseEntity<Todo> update(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String tag, @RequestBody JsonNode body) {
        return response(todos.update(session.owner(), id(id), tag, body));
    }

    @DeleteMapping("/todos/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String tag) {
        todos.delete(session.owner(), id(id), tag);
    }

    @GetMapping("/todo-series/{id}")
    ResponseEntity<Series> series(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return response(weekly.get(session.owner(), id(id)));
    }

    @PostMapping("/todo-series")
    ResponseEntity<Series> createSeries(@RequestAttribute(SESSION) Session session,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        return response(weekly.create(session.owner(), key, body));
    }

    @RequestMapping(path = "/todo-series/{id}", method = {PATCH, PUT})
    ResponseEntity<Series> split(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestParam String fromOccurrenceAt, @RequestHeader(value = "If-Match", required = false) String tag,
            @RequestBody JsonNode body) {
        return response(weekly.split(session.owner(), id(id), tag, fromOccurrenceAt, body));
    }

    @DeleteMapping("/todo-series/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void stop(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestParam String fromOccurrenceAt, @RequestHeader(value = "If-Match", required = false) String tag) {
        weekly.split(session.owner(), id(id), tag, fromOccurrenceAt, null);
    }
}
