/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */

package com.uoquo.cloud.feign;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.boot.autoconfigure.http.HttpMessageConverters;
import org.springframework.cloud.openfeign.support.SpringDecoder;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.HttpMessageConverterExtractor;

import com.uoquo.utils.StringUtil;
import com.uoquo.utils.json.JsonUtil;
import com.uoquo.utils.json.TypeToken;
import com.uoquo.web.ReturnData;

import feign.FeignException;
import feign.Response;
import feign.codec.DecodeException;

/**
 * 描述：feign接收数据后的解码器. <br>
 * 处理顺序：
 * <ol>
 *   <li>流式响应（二进制、文件）：直接返回字节数组、输入流或 Resource；</li>
 *   <li>空响应：基本类型返回默认值，其他类型返回 null；</li>
 *   <li>{@link ReturnData} 格式：成功则返回 data，失败则抛出远程服务异常；</li>
 *   <li>其他：降级为 Spring 的 HttpMessageConverter 处理.</li>
 * </ol>
 * 响应体只读取一次，第 4 步直接使用同一份字节，不再经过字符串转换.<br>
 * 日期：2018-01-24 17:18 <br>
 * 变更：
 * <pre>
 * Version      Date           ModifiedBy       Content
 * --------     ----------     ------------     -----------------------
 * 1.0          2018-01-24     xuhz.           创建
 * </pre>
 * @since   JDK 1.8
 * @version 2.0
 * @author  uoquo team
 */
public class FeignDecoder extends SpringDecoder {
    private static final Logger log = LoggerFactory.getLogger(FeignDecoder.class);

    /** 数据类型 -> ReturnData&lt;数据类型&gt;，避免重复构造 */
    private static final Map<Type, Type> RETURN_DATA_TYPES = new ConcurrentHashMap<>();

    private final ObjectFactory<HttpMessageConverters> messageConverters;

    public FeignDecoder(ObjectFactory<HttpMessageConverters> messageConverters) {
        super(messageConverters);
        this.messageConverters = messageConverters;
    }

    @Override
    public Object decode(final Response response, Type type) throws IOException, FeignException {
        // 1. 流式响应：直接返回原始内容
        if (FeignSupport.isStreamResponse(response)) {
            return handleStreamResponse(response, type);
        }
        // 2. 读取响应体（只读一次）
        byte[] bytes = FeignSupport.readBody(response);
        String text = new String(bytes, FeignSupport.charset(response));
        if (StringUtil.isNull(text)) {
            return emptyValue(type);
        }
        // 3. 自定义 ReturnData 格式
        ReturnData<?> data = parseReturnData(response, text, type);
        if (data != null) {
            if (!FeignSupport.isSuccess(data)) {
                throw FeignSupport.toRemoteException(data);
            }
            return data.getData();
        }
        // 4. 降级为 Spring HttpMessageConverter 处理（使用同一份字节）
        return decodeBySpring(response, bytes, type);
    }

    /**
     * 按 ReturnData 格式解析；解析失败（非 ReturnData 格式、数据类型不匹配等）返回 null.
     */
    private ReturnData<?> parseReturnData(Response response, String text, Type type) {
        try {
            Type respType = RETURN_DATA_TYPES.computeIfAbsent(type, t -> TypeToken.getParameterized(ReturnData.class, t).getType());
            ReturnData<?> data;
            // Feign 接收响应时跳过加解密，微服务间传递原始值
            try (FeignSupport.RawScope ignored = FeignSupport.rawScope()) {
                data = JsonUtil.deserialize(text, respType);
            }
            return data;
        } catch (RuntimeException e) {
            log.warn("feign decode parse json error. Request: {}, Response: {}", describe(response), FeignSupport.truncate(text, FeignSupport.LOG_BODY_MAX), e);
            return null;
        }
    }

    /**
     * 降级为 Spring 的 HttpMessageConverter 处理.
     */
    private Object decodeBySpring(Response response, byte[] bytes, Type type) throws IOException {
        if (!(type instanceof Class || type instanceof ParameterizedType || type instanceof WildcardType)) {
            throw new DecodeException(500,
                    "The response type[" + type + "] is not an instance of Class or ParameterizedType. Request: " + response.request(),
                    response.request());
        }
        try (FeignSupport.RawScope ignored = FeignSupport.rawScope()) {
            HttpMessageConverterExtractor<?> extractor = new HttpMessageConverterExtractor<>(type, messageConverters.getObject().getConverters());
            return extractor.extractData(new BufferedResponse(response, bytes));
        }
    }

    /**
     * 空响应：基本类型返回默认值（如 false、0），其他类型返回 null.
     */
    private static Object emptyValue(Type type) {
        if (type instanceof Class<?> clazz && clazz.isPrimitive() && clazz != void.class) {
            return Array.get(Array.newInstance(clazz, 1), 0);
        }
        return null;
    }

    /**
     * 实现流式响应处理逻辑.
     */
    private Object handleStreamResponse(Response response, Type type) throws IOException {
        Response.Body body = response.body();
        if (body == null) {
            log.warn("Stream response body is null. Request: {}", describe(response));
            return null;
        }
        // 根据目标类型返回不同结果（支持byte[]、InputStream、Resource）
        if (type instanceof Class<?> targetClass) {
            if (byte[].class.equals(targetClass)) {
                // 一次性读取（适合小文件），读取后关闭响应体
                try (Response.Body closeable = body; InputStream in = body.asInputStream()) {
                    return in.readAllBytes();
                }
            }
            if (InputStream.class.isAssignableFrom(targetClass)) {
                // 调用方关闭输入流时，同时关闭响应体（归还连接）
                return closeWith(body, body.asInputStream());
            }
            if (Resource.class.isAssignableFrom(targetClass)) {
                return new InputStreamResource(closeWith(body, body.asInputStream()));
            }
        }
        // 不支持的流式目标类型
        throw new DecodeException(415,
                "Unsupported stream response type: " + type + ". Request: " + response.request(),
                response.request());
    }

    /**
     * 包装输入流：关闭输入流时同时关闭响应体.
     */
    private static InputStream closeWith(Response.Body body, InputStream in) {
        return new FilterInputStream(in) {
            @Override
            public void close() throws IOException {
                try {
                    super.close();
                } finally {
                    body.close();
                }
            }
        };
    }

    private static String describe(Response response) {
        return response.request() == null ? "" : response.request().httpMethod() + " " + response.request().url();
    }

    /**
     * 已读取到内存中的响应：供 Spring 的 HttpMessageConverter 使用，避免再次读取与字符串转换.
     */
    private static final class BufferedResponse implements ClientHttpResponse {

        private final Response response;
        private final byte[] body;

        private BufferedResponse(Response response, byte[] body) {
            this.response = response;
            this.body = body;
        }

        @NonNull
        @Override
        public HttpStatusCode getStatusCode() {
            return HttpStatusCode.valueOf(response.status());
        }

        @NonNull
        @Override
        public String getStatusText() {
            return response.reason() == null ? "" : response.reason();
        }

        @Override
        public void close() {
            // 内容已在内存中，无需处理
        }

        @NonNull
        @Override
        public InputStream getBody() {
            return new ByteArrayInputStream(body);
        }

        @NonNull
        @Override
        public HttpHeaders getHeaders() {
            HttpHeaders headers = new HttpHeaders();
            response.headers().forEach((name, values) -> headers.put(name, new ArrayList<>(values)));
            return headers;
        }
    }
}
