package com.trustdesk.api.library;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/library")
public class LibraryController {

    private final AnswerLibrary library;

    public LibraryController(AnswerLibrary library) {
        this.library = library;
    }

    @GetMapping
    public List<LibraryEntryResponse> list() {
        return library.list();
    }

    /** Xoá một câu khỏi kho: lần sau gặp câu này, AI sẽ soạn mới. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        library.delete(id);
    }
}
