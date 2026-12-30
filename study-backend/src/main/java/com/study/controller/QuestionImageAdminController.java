package com.study.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.study.common.Result;
import com.study.service.QuestionImageAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/admin/questions")
@RequiredArgsConstructor
public class QuestionImageAdminController {
    private final QuestionImageAdminService images;

    @GetMapping("/{id}/images")
    public Result<?> get(@PathVariable long id) { return Result.success(images.get(id)); }

    @PostMapping("/{id}/image-assets")
    public Result<?> upload(@PathVariable long id, @RequestParam("usage") String usage,
                            @RequestParam("file") MultipartFile file) {
        return Result.success(images.upload(id, usage, file));
    }

    @PutMapping("/{id}/images")
    public Result<?> save(@PathVariable long id, @RequestBody JsonNode body) {
        return Result.success(images.save(id, body));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Result<?>> handle(ResponseStatusException ex) {
        int code = ex.getStatusCode().value();
        return ResponseEntity.status(code).body(Result.error(code, ex.getReason()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<?>> tooLarge(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(413).body(Result.error(413, "单张图片不能超过 10 MiB"));
    }
}
