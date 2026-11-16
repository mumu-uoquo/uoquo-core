/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */

package com.uoquo.cloud.feign;

import java.io.IOException;
import java.lang.reflect.Type;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.uoquo.utils.json.JsonUtil;
import com.uoquo.utils.json.TypeToken;
import com.uoquo.web.ReturnData;
import com.uoquo.web.exception.RemoteServiceException;

import feign.Response;
import feign.codec.ErrorDecoder;

/**
 * 描述：feign 非 2xx 响应的错误解码器. <br>
 * 处理顺序：
 * <ol>
 *   <li>响应体为 {@link ReturnData} 且 status 不是成功：返回对应的远程服务异常（保留错误码和消息）；</li>
 *   <li>503（没有可用的服务实例）：返回"服务不存在"的远程服务异常；</li>
 *   <li>其他：交给 Feign 默认的错误解码器（保留 HTTP 状态和响应体）.</li>
 * </ol>
 * 日期：2018-02-02 14:42 <br>
 * 变更：
 * <pre>
 * Version      Date           ModifiedBy       Content
 * --------     ----------     ------------     -----------------------
 * 1.0          2018-02-02     xuhz.           创建
 * 2.0          2026-11-13     xuhz.           保留 ReturnData 中的业务错误；不再吞掉异常；响应体只读取一次
 * </pre>
 * @since   JDK 1.8
 * @version 2.0
 * @author  uoquo team
 */
public class FeignErrorDecoder implements ErrorDecoder {
    private static final Logger log = LoggerFactory.getLogger(FeignErrorDecoder.class);

    /** ReturnData&lt;Object&gt;：错误响应不关心数据类型 */
    private static final Type RETURN_DATA_OBJECT = TypeToken.getParameterized(ReturnData.class, Object.class).getType();

    private final ErrorDecoder defaultDecoder = new ErrorDecoder.Default();

    @Override
    public Exception decode(String methodKey, Response response) {
        byte[] bytes;
        try {
            bytes = FeignSupport.readBody(response);
        } catch (IOException | RuntimeException e) {
            log.warn("远程调用[{}]的错误响应读取失败（HTTP {}）：{}", methodKey, response.status(), e.getMessage());
            return fallback(methodKey, response, new byte[0]);
        }
        String text = new String(bytes, FeignSupport.charset(response));
        // 1. 业务错误：ReturnData 格式且 status 不是成功，保留错误码和消息
        ReturnData<?> data = parseReturnData(text);
        if (data != null && data.getStatus() != null && !FeignSupport.isSuccess(data)) {
            return FeignSupport.toRemoteException(data);
        }
        log.warn("远程调用[{}]返回 HTTP {}：{}", methodKey, response.status(), FeignSupport.truncate(text, FeignSupport.LOG_BODY_MAX));
        // 2. 其他错误：Feign 默认解码器（已读取的响应体放回响应中，异常信息可以包含响应体）
        Exception cause = fallback(methodKey, response, bytes);
        // 3. 503：没有可用的服务实例
        if (response.status() == 503) {
            return new RemoteServiceException("服务不存在", cause);
        }
        return cause;
    }

    /**
     * 解析为 ReturnData；不是 ReturnData 格式时返回 null.
     */
    private static ReturnData<?> parseReturnData(String text) {
        try {
            ReturnData<?> data;
            try (FeignSupport.RawScope ignored = FeignSupport.rawScope()) {
                data = JsonUtil.deserialize(text, RETURN_DATA_OBJECT);
            }
            return data;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 使用 Feign 默认的错误解码器，响应体使用已读取的字节（原响应体已被读取并关闭）.
     */
    private Exception fallback(String methodKey, Response response, byte[] body) {
        Response copy = response.toBuilder().body(body).build();
        return defaultDecoder.decode(methodKey, copy);
    }
}
