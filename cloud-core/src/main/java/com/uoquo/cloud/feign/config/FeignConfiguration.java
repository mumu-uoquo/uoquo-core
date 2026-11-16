/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */

package com.uoquo.cloud.feign.config;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.boot.autoconfigure.http.HttpMessageConverters;
import org.springframework.cloud.openfeign.AnnotatedParameterProcessor;
import org.springframework.cloud.openfeign.FeignFormatterRegistrar;
import org.springframework.cloud.openfeign.annotation.PathVariableParameterProcessor;
import org.springframework.cloud.openfeign.annotation.RequestHeaderParameterProcessor;
import org.springframework.cloud.openfeign.annotation.RequestParamParameterProcessor;
import org.springframework.cloud.openfeign.support.SpringMvcContract;
import org.springframework.context.annotation.Bean;
import org.springframework.core.convert.ConversionService;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.format.FormatterRegistry;

import com.uoquo.cloud.feign.FeignDecoder;
import com.uoquo.cloud.feign.FeignEncoder;
import com.uoquo.cloud.feign.FeignErrorDecoder;
import com.uoquo.cloud.feign.converter.MapFormHttpMessageConverter;
import com.uoquo.cloud.feign.processor.DateFormatter;

import feign.Contract;
import feign.Logger;
import feign.codec.Decoder;
import feign.codec.Encoder;
import feign.codec.ErrorDecoder;
import feign.form.spring.SpringFormEncoder;

/**
 * 描述：自定义feign相关配置，方便spring加载. <br>
 * 日期：2018-01-24 15:49 <br>
 * 变更：
 * <pre>
 * Version      Date           ModifiedBy       Content
 * --------     ----------     ------------     -----------------------
 * 1.0          2018-01-24     xuhz.           创建
 * </pre>
 * @since   JDK 1.8
 * @version 1.0
 * @author  uoquo team
 */
public class FeignConfiguration implements FeignFormatterRegistrar {
    private final org.slf4j.Logger log = LoggerFactory.getLogger(getClass());

    /**
     * http请求时：将Map转为 www-form-urlencoded 发送数据.<br>
     * feign 传输map的处理
     */
    @Bean
    public MapFormHttpMessageConverter mapFormHttpMessageConverter() {
        log.debug("Feign 加载BEAN：MapFormHttpMessageConverter");
        return new MapFormHttpMessageConverter();
    }

    /**
     * feign日志级别：按 debug 模式切换.<br>
     * 判断条件：{@code feign.Logger} 或本类的日志级别为 DEBUG（二者继承根级别，全局或单独开启 DEBUG 都生效）。<br>
     * <pre>
     * FULL ：debug 模式，记录请求和响应的头文件、正文和元数据（含签名、token，仅排查问题时开启）。
     * BASIC：非 debug 模式，只记录请求方法和URL以及响应状态代码和执行时间。
     * </pre>
     * 注意：级别在 Feign 子容器创建时确定，运行中调整日志级别需要重启应用才会生效。
     */
    @Bean  
    public Logger.Level feignLoggerLevel() {
        // debug 模式：FULL，记录请求头和请求/响应体（含签名、token，仅排查问题时使用）
        // 非 debug 模式：BASIC，只记录请求方法、URL、状态码和耗时
        boolean debug = LoggerFactory.getLogger(Logger.class).isDebugEnabled() || log.isDebugEnabled();
        Logger.Level level = debug ? Logger.Level.FULL : Logger.Level.BASIC;
        log.debug("Feign 加载BEAN：Logger.Level.{}", level);
        return level;
    }
    
    /**
     * 自定义feign编码器.<br>
     * @param messageConverters 消息内容
     * @return 参数编码器
     */
    @Bean
    public Encoder feignEncoder(ObjectFactory<HttpMessageConverters> messageConverters) {
        log.debug("Feign 加载BEAN：SpringFormEncoder");
        // 因为先经过SpringFormEncoder，所以当请求体为空时将由SpringFormEncode直接处理，不再进入FeignEncoder处理
        return new SpringFormEncoder(new FeignEncoder(messageConverters));
    }

    /**
     * 自定义feign解码器.<br>
     * @param messageConverters 消息内容
     * @return 参数解码器
     */
    @Bean
    public Decoder feignDecoder(ObjectFactory<HttpMessageConverters> messageConverters) {
        log.debug("Feign 加载BEAN：FeignDecoder");
        return new FeignDecoder(messageConverters);
    }
    
    /**
     * 自定义feign error解码器.<br>
     * @return error解码器
     */
    @Bean
    public ErrorDecoder feignErrorDecoder() {
        log.debug("Feign 加载BEAN：FeignErrorDecoder");
        return new FeignErrorDecoder();
    }
    
    // FeignHeaderInterceptor 已移到 CloudConfig（自动配置）中注册，此处不再注册 RequestInterceptor：
    // Feign 子容器会同时收集父容器和子容器中的 RequestInterceptor，两处注册会导致同一个拦截器被执行两次
    
    /*
    @Bean
    public Retryer feignRetryer() {
        //TODO 重试间隔为100ms，最大重试时间为1s,重试次数为2次
        return new Retryer.Default(100, SECONDS.toMillis(1), 2);
    }
    */

    /**
     * 自定义Contract.<br>
     * 增加了自定义参数注解
     * @param feignConversionService feignConversionService
     */
    @Bean
    public Contract feignContract(ConversionService feignConversionService) {
        log.debug("Feign 加载BEAN：SpringMvcContract");
        List<AnnotatedParameterProcessor> annotatedArgumentResolvers = new ArrayList<>();
        // default of springMvc
        annotatedArgumentResolvers.add(new PathVariableParameterProcessor());
        annotatedArgumentResolvers.add(new RequestParamParameterProcessor());
        annotatedArgumentResolvers.add(new RequestHeaderParameterProcessor());
        // 自定义processor
        // feign自身的param注解，不重写，防止与原有的冲突
        // annotatedArgumentResolvers.add(new FeignParamProcessor());
        //annotatedArgumentResolvers.add(new RequestParamProcessor());
        
        if (feignConversionService == null) {
            feignConversionService = new DefaultConversionService();
        }
        return new SpringMvcContract(annotatedArgumentResolvers, feignConversionService);
    }
    
    /**
     * 参数为日期时的格式化.
     * @see org.springframework.format.FormatterRegistrar#registerFormatters(org.springframework.format.FormatterRegistry)
     */
    @Override
    public void registerFormatters(FormatterRegistry registry) {
        log.debug("Feign addFormatter：DateFormatter");
        registry.addFormatter(new DateFormatter());
    }
}
