/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */

package com.uoquo.cloud.feign;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.seata.core.context.RootContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.uoquo.cloud.ServiceAppKeyRegister;
import com.uoquo.utils.Config;
import com.uoquo.utils.CurrentUser;
import com.uoquo.utils.IDGenerator;
import com.uoquo.utils.SignParamUtil;
import com.uoquo.utils.StringUtil;
import com.uoquo.utils.json.JsonUtil;
import com.uoquo.utils.spring.RedisUtil;
import com.uoquo.web.BaseCacheKey;

import feign.RequestInterceptor;
import feign.RequestTemplate;

/**
 * 描述：设置请求头信息. <br>
 * 说明：将当前用户信息放入请求头，并对参数进行签名. <br>
 * 处理顺序：
 * <ol>
 *   <li>补全 {@link CurrentUser}：应用身份（appkey、secret）、nonce、设备ID、操作人。与请求上下文无关，异步任务、事件监听器等线程中同样需要；</li>
 *   <li>将 {@link CurrentUser} 中的信息放入请求头；</li>
 *   <li>用同一组值计算签名，并放入签名相关的请求头.</li>
 * </ol>
 * 复用：Feign 为每次调用创建一个 {@link RequestTemplate}，只在调用的线程中使用；但同一次调用的重试会再次执行拦截器，
 *      因此设置请求头时必须能重复执行（见 {@link #setHeader}）.<br>
 * 日期：2018-05-15 18:58 <br>
 * 变更：
 * <pre>
 * Version      Date           ModifiedBy       Content
 * --------     ----------     ------------     -----------------------
 * 1.0          2018-05-15     xuhz.           创建
 * </pre>
 * @since   JDK 1.8
 * @version 1.0
 * @author  uoquo team
 */
public class FeignHeaderInterceptor implements RequestInterceptor {
    private static final Logger log = LoggerFactory.getLogger(FeignHeaderInterceptor.class);

    @Override
    public void apply(RequestTemplate template) {
        // 1. 补全 CurrentUser（应用身份、nonce、设备ID、操作人）
        completeCurrentUser();
        // 2. 将 CurrentUser 中的信息放入请求头（签名使用的也是这些值）
        putUserInfo(template);
        // 3. 计算签名
        String timestamp = Long.toString(Clock.systemUTC().millis());
        String globalSecret = resolveGlobalSecret();
        String signParams = SignParamUtil.sign(CurrentUser.getAppkey(), CurrentUser.getAppSecret(), CurrentUser.getToken(),
                CurrentUser.getLanguage(), CurrentUser.getNonce(), CurrentUser.getDeviceId(), timestamp,
                buildParam(template), template.body());
        String signGlobal = (signParams == null) ? null : SignParamUtil.sign(signParams + timestamp, globalSecret);
        String feignSign = (signGlobal == null) ? null : SignParamUtil.sign(signParams + signGlobal, globalSecret);
        // 5. 放入签名相关的请求头
        if (signParams != null) {
            setHeader(template, CurrentUser.SIGN_APP, signParams);
        } else {
            log.error("feign calc params signature error. appid={}, token={}", CurrentUser.getAppkey(), CurrentUser.getToken());
        }
        if (signGlobal != null) {
            setHeader(template, CurrentUser.GATEWAY_SIGN, signGlobal);
            setHeader(template, CurrentUser.GATEWAY_TIME, timestamp);
        } else {
            log.error("feign calc global signature error. signParams={}", signParams);
        }
        if (feignSign != null) {
            setHeader(template, CurrentUser.FEIGN_SIGN, feignSign);
        } else {
            log.warn("feign calc feign signature error. signParams={} signGlobal={}", signParams, signGlobal);
        }
        setHeader(template, CurrentUser.TIME, timestamp);
    }

    /**
     * 补全 {@link CurrentUser}：应用身份、设备ID、操作人.
     */
    private static void completeCurrentUser() {
        // 应用身份：没有 appkey 时以本服务名作为 appkey 和 secret（服务启动时已登记到 Redis）
        if (StringUtil.isNull(CurrentUser.getAppkey())) {
            String name = ServiceAppKeyRegister.getAppName();
            if (StringUtil.isNull(name)) {
                throw new IllegalStateException("未配置[app.name]，无法以本服务的身份发起 Feign 调用");
            }
            CurrentUser.setAppkey(name);
            CurrentUser.setAppSecret(name);
        } else if (StringUtil.isNull(CurrentUser.getAppSecret())) {
            // appkey 存在但没有 secret：上下文状态不一致（应用未登记或已禁用），明确报错，不使用不完整的状态签名
            throw new IllegalStateException(String.format("当前 appkey[%s] 没有对应的 secret，无法为 Feign 请求签名", CurrentUser.getAppkey()));
        }
        // nonce：沿用已有的（便于跨服务日志追踪），没有则生成一个。
        // 写入 CurrentUser 后，同一线程中的后续调用会沿用它；定时任务等线程复用时，该 nonce 会延续，影响不大
        if (StringUtil.isNull(CurrentUser.getNonce())) {
            CurrentUser.setNonce(IDGenerator.getNextULID());
        }
        // 设备ID：没有时使用应用的实例标识（spring.application.index，未配置则为应用名）；应用级常量，可以保留在 CurrentUser 中
        if (StringUtil.isNull(CurrentUser.getDeviceId())) {
            String index = Config.getString("spring.application.index");
            CurrentUser.setDeviceId(StringUtil.notNull(index) ? index : Config.getString("app.name"));
        }
        // 操作人：没有操作人（定时任务等）时，操作人ID为空字符串
        if (CurrentUser.getInfo().getUserId() == null) {
            CurrentUser.getInfo().setUserId("");
        }
    }

    /**
     * 将 Feign 的查询参数转换为签名使用的参数（同名多值以JSON数组表示）.
     */
    private static TreeMap<String, String> buildParam(RequestTemplate template) {
        TreeMap<String, String> param = new TreeMap<>();
        Map<String, Collection<String>> query = template.queries();
        query.forEach((k, v) -> {
            if (v == null) {
                param.put(k, null);
                return;
            }
            List<String> list = new ArrayList<>();
            v.forEach(item -> {
                try {
                    list.add(URLDecoder.decode(item, StandardCharsets.UTF_8));
                } catch (Exception e) {
                    log.warn("feign URLDecoder.decode({}) error.", item, e);
                }
            });
            if (list.isEmpty()) {
                param.put(k, "");
            } else if (list.size() == 1) {
                param.put(k, list.getFirst());
            } else {
                param.put(k, JsonUtil.serialize(list));
            }
        });
        return param;
    }

    /**
     * 获取全局通讯密钥：优先使用当前上下文中的值（Web请求由拦截器设置），没有则读取 Redis.<br>
     * 全局密钥不写入 {@link CurrentUser}：其他线程中保留的值在密钥变更后会一直失效。
     */
    private static String resolveGlobalSecret() {
        String secret = CurrentUser.getGlobalSecret();
        if (StringUtil.isNull(secret)) {
            secret = RedisUtil.getLocalCache(BaseCacheKey.GLOBAL_SECRET, String.class);
        }
        if (StringUtil.isNull(secret)) {
            log.error("Redis 中没有全局通讯密钥（GLOBAL_SECRET），无法为 Feign 请求签名");
            throw new IllegalStateException("未缓存全局通讯密钥，无法为 Feign 请求签名");
        }
        return secret;
    }

    /**
     * 将 {@link CurrentUser} 中的信息放入请求头.
     * @param template 请求模板
     */
    protected void putUserInfo(RequestTemplate template) {
        // 应用信息
        setHeaderIfNotNull(template, CurrentUser.APPID, CurrentUser.getAppkey());
        setHeaderIfNotNull(template, CurrentUser.APP_TYPE, CurrentUser.getAppType());
        setHeaderIfNotNull(template, CurrentUser.APP_VERSION, CurrentUser.getAppVersion());
        // 请求信息
        setHeaderIfNotNull(template, CurrentUser.TOKEN, CurrentUser.getToken());
        setHeaderIfNotNull(template, CurrentUser.USER_LANGUAGE, CurrentUser.getLanguage());
        setHeaderIfNotNull(template, CurrentUser.NONCE, CurrentUser.getNonce());
        setHeaderIfNotNull(template, CurrentUser.DEVICE_ID, CurrentUser.getDeviceId());
        setHeaderIfNotNull(template, CurrentUser.TRACE_ID, CurrentUser.getTraceId());
        setHeaderIfNotNull(template, CurrentUser.CLIENT_IP, CurrentUser.getClientIp());
        // 分布式事物ID
        setHeaderIfNotNull(template, RootContext.KEY_XID, RootContext.getXID());

        // 用户信息
        CurrentUser.UserInfo user = CurrentUser.getInfo();
        setHeaderIfNotNull(template, CurrentUser.USER_ID, user.getUserId());
        if (StringUtil.notNull(user.getUserName())) {
            setHeader(template, CurrentUser.USER_NAME, URLEncoder.encode(user.getUserName(), StandardCharsets.UTF_8));
        }
        if (StringUtil.notNull(user.getRealName())) {
            setHeader(template, CurrentUser.USER_REAL_NAME, URLEncoder.encode(user.getRealName(), StandardCharsets.UTF_8));
        }
        if (StringUtil.notNull(user.getInstituteId())) {
            setHeader(template, CurrentUser.USER_INSTITUTE_ID, String.valueOf(user.getInstituteId()));
        }
        if (StringUtil.notNull(user.getOfficeId())) {
            setHeader(template, CurrentUser.USER_OFFICE_ID, String.valueOf(user.getOfficeId()));
        }
        if (StringUtil.notNull(user.getCurrentRoleId())) {
            setHeader(template, CurrentUser.USER_ROLE_ID, String.valueOf(user.getCurrentRoleId()));
        }
        if (user.getCurrentRoleId() != null) {
            setHeader(template, CurrentUser.USER_ROLE_ID, String.valueOf(user.getCurrentRoleId()));
        }
        // WARNING：以下三个LIST可能导致请求header头超大，出现400的错误风险，请谨慎使用
        if (user.getRoleList() != null && !user.getRoleList().isEmpty()) {
            setHeader(template, CurrentUser.USER_ROLE_LIST, JsonUtil.serialize(user.getRoleList()));
        }
        if (user.getOfficeList() != null && !user.getOfficeList().isEmpty()) {
            setHeader(template, CurrentUser.USER_OFFICE_LIST, JsonUtil.serialize(user.getOfficeList()));
        }
        if (user.getGroupList() != null && !user.getGroupList().isEmpty()) {
            setHeader(template, CurrentUser.USER_GROUP_LIST, JsonUtil.serialize(user.getGroupList()));
        }
    }

    /**
     * 值非空时设置请求头.
     */
    private static void setHeaderIfNotNull(RequestTemplate template, String name, String value) {
        if (StringUtil.notNull(value)) {
            setHeader(template, name, value);
        }
    }

    /**
     * 设置请求头.<br>
     * Feign 的 {@code RequestTemplate.header} 是追加而不是覆盖。同一次调用的重试会再次执行拦截器，
     * 因此先移除同名请求头再添加，保证只有一份。<br>
     * 只处理要设置的请求头：值为空时调用方不会调用本方法，业务参数或其他拦截器设置的其他请求头不受影响。
     */
    private static void setHeader(RequestTemplate template, String name, String value) {
        template.removeHeader(name);
        template.header(name, value);
    }
}
