package com.study.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.study.common.Result;
import com.study.service.ProductImportService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController @RequestMapping("/admin/products") @RequiredArgsConstructor
public class ProductAdminController {
    private final ProductImportService service;
    private final com.study.service.ManualProductService manual;
    private final com.study.service.ProductOrderService orders;
    @GetMapping("/manual") public Result<?> manual(){return Result.success(manual.list());}
    @PostMapping("/manual") public Result<?> createManual(@RequestBody JsonNode body){return Result.success(manual.save(null,body));}
    @PostMapping("/manual/{id}") public Result<?> updateManual(@PathVariable long id,@RequestBody JsonNode body){return Result.success(manual.save(id,body));}
    @PostMapping("/manual/images") public Result<?> uploadManualImage(@RequestParam("file") MultipartFile file){return Result.success(manual.upload(file));}
    @GetMapping("/gifts/{id}/skus") public Result<?> skus(@PathVariable long id){return Result.success(service.maintainedSkus(id));}
    @PostMapping("/gifts/{id}/maintain") public Result<?> maintain(@PathVariable long id,@RequestBody JsonNode body){service.maintain(id,body);return Result.success();}
    @PostMapping("/gifts/{id}/content") public Result<?> content(@PathVariable long id,@RequestBody JsonNode body){return Result.success(service.updatePublishedContent(id,body.path("content"),body.path("version").asInt(-1)));}
    @GetMapping("/orders") public Result<?> orders(){return Result.success(orders.orders());}
    @PostMapping("/orders/{id}/{action}") public Result<?> transition(@PathVariable long id,@PathVariable String action,@RequestBody JsonNode body){orders.transition(id,action,body.path("company").asText(),body.path("tracking").asText(),body.path("reason").asText());return Result.success();}
    @GetMapping("/drafts") public Result<?> list(){return Result.success(service.drafts());}
    @GetMapping("/gifts") public Result<?> products(){return Result.success(service.products());}
    @GetMapping("/drafts/{id}") public Result<?> get(@PathVariable long id){return Result.success(service.draft(id));}
    @PostMapping("/drafts") public Result<?> save(@RequestBody JsonNode body){return Result.success(service.save(body.path("content"),body.hasNonNull("version")?body.path("version").asInt():null));}
    @PostMapping("/drafts/{id}") public Result<?> update(@PathVariable long id,@RequestBody JsonNode body){return Result.success(service.update(id,body.path("content"),body.path("version").asInt(-1)));}
    @PostMapping("/drafts/{id}/publish") public Result<?> publish(@PathVariable long id,@RequestBody JsonNode body){return Result.success(service.publish(id,body.path("version").asInt(-1)));}
    @PostMapping("/gifts/{id}/deactivate") public Result<?> deactivate(@PathVariable long id){service.deactivate(id);return Result.success();}
    @PostMapping("/gifts/{id}/activate") public Result<?> activate(@PathVariable long id){service.activate(id);return Result.success();}
}
