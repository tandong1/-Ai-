package com.study.controller;

import com.study.common.BusinessException;
import com.study.common.Result;
import com.study.service.AnnouncementService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/announcements")
@RequiredArgsConstructor
public class AnnouncementController {
    private final AnnouncementService service;

    @GetMapping
    public Result<?> list(@RequestParam(defaultValue = "1") int page,
                          @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(service.list(page, pageSize));
    }

    @GetMapping("/home")
    public Result<?> home() { return Result.success(service.home()); }

    @GetMapping("/feed")
    public Result<?> feed(@RequestParam(defaultValue = "1") int page,
                          @RequestParam(defaultValue = "5") int pageSize,
                          @RequestParam(required = false) Long excludeId) {
        return Result.success(service.feed(page, pageSize, excludeId));
    }

    @GetMapping("/{id}")
    public Result<?> detail(@PathVariable long id) { return Result.success(service.detail(id)); }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<?>> businessError(BusinessException error) {
        return ResponseEntity.status(error.getCode()).body(Result.error(error.getCode(), error.getMessage()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Result<?>> invalidParameter() {
        return ResponseEntity.badRequest().body(Result.error(400, "请求参数格式不正确"));
    }
}
