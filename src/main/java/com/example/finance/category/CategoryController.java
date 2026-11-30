package com.example.finance.category;

import com.example.finance.category.dto.*;
import com.example.finance.security.CurrentUserId;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import java.util.List;

@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController {
    private final CategoryService service;

    public CategoryController(CategoryService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<CategoryResponse> create(
            @CurrentUserId Long userId,
            @Valid @RequestBody CreateCategoryRequest req) {
        CategoryResponse created = service.create(userId, req);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri()).body(created);
    }

    @GetMapping
    public List<CategoryResponse> list(@CurrentUserId Long userId) {
        return service.list(userId);
    }

    @PutMapping("/{id}")
    public CategoryResponse update(
            @CurrentUserId Long userId,
            @PathVariable Long id,
            @Valid @RequestBody UpdateCategoryRequest req) {
        return service.update(userId, id, req);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @CurrentUserId Long userId,
            @PathVariable Long id) {
        service.delete(userId, id);
        return ResponseEntity.noContent().build();   // 204
    }
}