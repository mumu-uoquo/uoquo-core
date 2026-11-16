/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */

package com.uoquo.cloud.feign;

import java.lang.reflect.Type;

import org.springframework.beans.factory.ObjectFactory;
import org.springframework.boot.autoconfigure.http.HttpMessageConverters;
import org.springframework.cloud.openfeign.support.SpringEncoder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import com.uoquo.utils.json.JsonUtil;

import feign.RequestTemplate;
import feign.codec.EncodeException;

/**
 * 描述：自定义信息编码器. <br>
 * 处理顺序：自定义 POJO 以 JSON 编码（原始值，不加密）；其他类型（基本类型、String、集合、Map、数组等）交给 Spring 的编码器处理.<br>
 * 备注：只有含body的请求才会走该编码器，不是所有请求（详见源码{@link feign.ReflectiveFeign.ParseHandlersByName#apply}）！！因此用拦截器FeignHeaderInterceptor替代<br>
 * 日期：2018-01-24 15:54 <br>
 * 变更：
 * <pre>
 * Version      Date           ModifiedBy       Content
 * --------     ----------     ------------     -----------------------
 * 1.0          2018-01-24     xuhz.           创建
 * 2.0          2026-11-13     xuhz.           POJO 判断排除 java.* 类型；序列化失败直接抛出异常，不再回退到 Spring 编码器
 * </pre>
 * @since   JDK 1.8
 * @version 2.0
 * @author  uoquo team
 */
public class FeignEncoder extends SpringEncoder {

    public FeignEncoder(ObjectFactory<HttpMessageConverters> messageConverters) {
        super(messageConverters);
    }

    @Override
    public void encode(Object requestBody, Type bodyType, RequestTemplate request) throws EncodeException {
        if (requestBody != null && isPojo(bodyType)) {
            String json;
            try (FeignSupport.RawScope ignored = FeignSupport.rawScope()) {
                json = JsonUtil.serialize(requestBody);
            } catch (RuntimeException e) {
                throw new EncodeException("远程调用入参序列化失败：" + bodyType.getTypeName(), e);
            }
            request.body(json);
            request.header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
            return;
        }
        // 基本类型、String、集合、Map、数组等：交给 Spring 的编码器处理
        super.encode(requestBody, bodyType, request);
    }

    /**
     * 判断是否为自定义 POJO：排除基本类型、数组、枚举，以及 java.* 包下的类（包装类型、String、Date、集合、Map 等）.
     */
    private static boolean isPojo(Type type) {
        if (!(type instanceof Class<?> clazz)) {
            return false;
        }
        return !clazz.isPrimitive()
                && !clazz.isArray()
                && !clazz.isEnum()
                && !clazz.getName().startsWith("java.");
    }
}
