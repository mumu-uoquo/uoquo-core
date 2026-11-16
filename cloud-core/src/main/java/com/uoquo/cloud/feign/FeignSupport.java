/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */
package com.uoquo.cloud.feign;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collection;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.InvalidMediaTypeException;

import com.uoquo.utils.CurrentUser;
import com.uoquo.web.ReturnData;
import com.uoquo.web.SystemReturnCode;
import com.uoquo.web.exception.RemoteServiceException;

import feign.Response;
import feign.codec.DecodeException;

/**
 * 描述：Feign 编解码器共用的工具方法. <br>
 * 包括：原始值作用域、响应体读取（限制大小、只读一次）、字符集、流式响应判断、业务异常转换.
 */
final class FeignSupport {

    /** 普通响应体的最大字节数，超过则拒绝解析，避免整体读入内存导致 OOM. */
    static final int MAX_BODY_BYTES = 16 * 1024 * 1024;

    /** 日志中输出响应体的最大字符数. */
    static final int LOG_BODY_MAX = 512;

    private FeignSupport() {
    }

    /**
     * 原始值作用域：作用域内 Feign 的请求或响应不做加解密（微服务间传递原始值）.<br>
     * 用法：{@code try (RawScope ignored = FeignSupport.rawScope()) { ... }}
     */
    interface RawScope extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * 进入原始值作用域，关闭时恢复之前的状态.
     */
    static RawScope rawScope() {
        boolean previous = CurrentUser.isFeignRequest();
        CurrentUser.setFeignRequest(true);
        return () -> CurrentUser.setFeignRequest(previous);
    }

    /**
     * 判断是否是流式响应（二进制流、文件类型，或带有 X-Stream 标记）.
     */
    static boolean isStreamResponse(Response response) {
        Collection<String> contentTypes = response.headers().get(HttpHeaders.CONTENT_TYPE);
        if (contentTypes == null || contentTypes.isEmpty()) {
            return false;
        }
        String contentType = contentTypes.iterator().next().toLowerCase();
        return contentType.contains("application/octet-stream")
                || contentType.contains("binary")
                || contentType.matches("application/(pdf|zip|excel)|image/.*|video/.*")
                || response.headers().containsKey("X-Stream");
    }

    /**
     * 读取响应体（只读一次，并关闭响应体）.
     * @throws DecodeException 响应体超过 {@link #MAX_BODY_BYTES}
     */
    static byte[] readBody(Response response) throws IOException {
        Response.Body body = response.body();
        if (body == null) {
            return new byte[0];
        }
        try (Response.Body closeable = body; InputStream in = body.asInputStream()) {
            byte[] bytes = in.readNBytes(MAX_BODY_BYTES + 1);
            if (bytes.length > MAX_BODY_BYTES) {
                throw new DecodeException(response.status(),
                        "响应体超过 " + MAX_BODY_BYTES + " 字节，无法作为普通响应解析，请使用流式类型接收",
                        response.request());
            }
            return bytes;
        }
    }

    /**
     * 响应体的字符集：取自 Content-Type 的 charset 参数，没有则为 UTF-8.
     */
    static Charset charset(Response response) {
        Collection<String> values = response.headers().get(HttpHeaders.CONTENT_TYPE);
        if (values != null && !values.isEmpty()) {
            try {
                Charset charset = MediaType.parseMediaType(values.iterator().next()).getCharset();
                if (charset != null) {
                    return charset;
                }
            } catch (InvalidMediaTypeException ignored) {
                // Content-Type 不合法时使用默认字符集
            }
        }
        return StandardCharsets.UTF_8;
    }

    /**
     * 是否成功（status 为 SUCCESS）.
     */
    static boolean isSuccess(ReturnData<?> data) {
        return SystemReturnCode.SUCCESS.getCode().equals(data.getStatus());
    }

    /**
     * 将 ReturnData 中的错误信息转换为远程服务异常.
     */
    static RemoteServiceException toRemoteException(ReturnData<?> data) {
        RemoteServiceException error = new RemoteServiceException();
        error.setStatus(data.getStatus());
        error.setCode(data.getCode());
        error.setLevel(data.getLevel());
        error.setMesg(data.getMessage());
        if (data.getData() != null) {
            error.setTrace(data.getData().toString());
        }
        return error;
    }

    /**
     * 截断日志中的长文本.
     */
    static String truncate(String text, int max) {
        if (text == null || text.length() <= max) {
            return text;
        }
        return text.substring(0, max) + "...(共" + text.length() + "个字符)";
    }
}
