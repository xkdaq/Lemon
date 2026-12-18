package com.lemon.config;

import com.lemon.common.PhoneMask;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.SerializationConfig;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.BeanPropertyWriter;
import tools.jackson.databind.ser.ValueSerializerModifier;

/**
 * 管理后台接口返回的手机号一律脱敏（198****5659）：所有对象里名为 phone 的字符串字段，
 * 只要当前请求是 /api/admin/**，序列化时就打码。用户端接口（用户看自己的手机号）不受影响。
 * 后台按手机号搜索照样能用（搜索在服务端做）；需要完整号码时，用户详情里单独查看（会记日志）。
 */
@Configuration
public class AdminPhoneMaskConfig {

    static final String ADMIN_PREFIX = "/api/admin/";

    @Bean
    public JacksonModule adminPhoneMaskModule() {
        SimpleModule module = new SimpleModule("admin-phone-mask");
        module.setSerializerModifier(new ValueSerializerModifier() {
            @Override
            public List<BeanPropertyWriter> changeProperties(SerializationConfig config, BeanDescription.Supplier beanDesc,
                                                             List<BeanPropertyWriter> props) {
                for (BeanPropertyWriter w : props) {
                    if ("phone".equals(w.getName()) && w.getType().getRawClass() == String.class && !w.hasSerializer()) {
                        w.assignSerializer(MASK);
                    }
                }
                return props;
            }
        });
        return module;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final ValueSerializer<Object> MASK = (ValueSerializer) new ValueSerializer<String>() {
        @Override
        public void serialize(String value, JsonGenerator gen, SerializationContext ctxt) {
            gen.writeString(isAdminRequest() ? PhoneMask.mask(value) : value);
        }
    };

    static boolean isAdminRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest req = attrs.getRequest();
            return req.getRequestURI() != null && req.getRequestURI().startsWith(ADMIN_PREFIX);
        }
        return false;
    }
}
