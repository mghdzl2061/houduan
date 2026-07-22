package com.liucang.doorplate.controller;

import com.liucang.doorplate.common.ApiResponse;
import com.liucang.doorplate.common.BusinessException;
import com.liucang.doorplate.security.RequestContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
public class FileController {
    private final Path uploadDir;
    private final Set<String> allowed = Set.of("jpg", "jpeg", "png", "gif", "pdf");

    public FileController(@Value("${app.upload-dir:uploads}") String uploadDir) {
        this.uploadDir = Path.of(uploadDir).toAbsolutePath().normalize();
    }

    @PostMapping("/api/files/upload")
    public ApiResponse<Map<String, String>> upload(@RequestParam("file") MultipartFile file,
                                                   HttpServletRequest request) throws Exception {
        RequestContext.user(request);
        return save(file);
    }

    @PostMapping("/api/public/files/upload")
    public ApiResponse<Map<String, String>> publicUpload(@RequestParam("file") MultipartFile file) throws Exception {
        return save(file);
    }

    private ApiResponse<Map<String, String>> save(MultipartFile file) throws Exception {
        if (file.isEmpty()) throw new BusinessException("请选择文件");
        String original = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename();
        String ext = original.contains(".") ? original.substring(original.lastIndexOf('.') + 1).toLowerCase() : "";
        if (!allowed.contains(ext)) throw new BusinessException("仅支持 jpg、png、gif 或 pdf 文件");
        Files.createDirectories(uploadDir);
        String name = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        file.transferTo(uploadDir.resolve(name));
        return ApiResponse.ok(Map.of("url", "/uploads/" + name, "originalName", original));
    }
}

