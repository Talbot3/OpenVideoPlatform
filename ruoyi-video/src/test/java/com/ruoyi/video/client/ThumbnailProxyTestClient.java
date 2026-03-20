package com.ruoyi.video.client;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 缩略图代理功能端到端测试客户端
 * 使用HTTP客户端直接测试API
 */
public class ThumbnailProxyTestClient {

    private static final String BASE_URL = "http://127.0.0.1:8080";
    private static final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public static void main(String[] args) {
        System.out.println("========================================");
        System.out.println("缩略图代理功能端到端测试");
        System.out.println("========================================");
        System.out.println();

        // 测试1: 获取视频列表（需要登录）
        System.out.println("[1] 测试视频列表API");
        testVideoList();
        System.out.println();

        // 测试2: 测试缩略图代理端点（无需登录测试404）
        System.out.println("[2] 测试缩略图代理端点（不存在的视频）");
        testThumbnailProxyNotFound();
        System.out.println();

        System.out.println("========================================");
        System.out.println("测试完成");
        System.out.println("========================================");
    }

    private static void testVideoList() {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(BASE_URL + "/video/video/list?pageNum=1&pageSize=10"))
                    .header("Accept", "application/json")
                    .GET()
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            System.out.println("状态码: " + response.statusCode());
            System.out.println("响应体: " + response.body());

            // 预期返回401（需要登录）
            if (response.statusCode() == 401) {
                System.out.println("✅ API工作正常（返回401未授权，符合预期）");
            } else if (response.statusCode() == 200) {
                System.out.println("✅ API返回200");
                // 检查响应中是否包含代理URL
                if (response.body().contains("/thumbnail/proxy")) {
                    System.out.println("✅ 响应中包含代理URL");
                }
            }
        } catch (Exception e) {
            System.out.println("❌ 请求失败: " + e.getMessage());
        }
    }

    private static void testThumbnailProxyNotFound() {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(BASE_URL + "/video/video/99999/thumbnail/proxy"))
                    .header("Accept", "image/jpeg")
                    .GET()
                    .build();

            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());

            System.out.println("状态码: " + response.statusCode());
            System.out.println("内容类型: " + response.headers().firstValue("Content-Type").orElse("N/A"));

            // 预期返回401（需要登录）或404（视频不存在）
            if (response.statusCode() == 401) {
                System.out.println("✅ 代理端点工作正常（返回401未授权，符合预期）");
            } else if (response.statusCode() == 404) {
                System.out.println("✅ 代理端点工作正常（返回404未找到，符合预期）");
            } else if (response.statusCode() == 200) {
                System.out.println("✅ 代理端点返回图片数据");
                System.out.println("图片大小: " + response.body().length + " bytes");

                // 检查缓存头
                response.headers().firstValue("Cache-Control").ifPresent(cache -> {
                    System.out.println("缓存控制: " + cache);
                });
            }
        } catch (Exception e) {
            System.out.println("❌ 请求失败: " + e.getMessage());
        }
    }
}
