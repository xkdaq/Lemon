package com.lemon.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.lemon.common.PhoneMask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

class AdminPhoneMaskConfigTest {

    record UserBrief(Long id, String phone, String nickname) {
    }

    private final JsonMapper mapper = JsonMapper.builder()
            .addModule(new AdminPhoneMaskConfig().adminPhoneMaskModule()).build();

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
    }

    private void request(String uri) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", uri);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));
    }

    @Test
    void masksPhoneOnlyForAdminRequests() {
        UserBrief u = new UserBrief(1L, "19861215659", "lavender");
        request("/api/admin/app-users");
        assertThat(mapper.writeValueAsString(u)).contains("\"phone\":\"198****5659\"").contains("lavender");

        request("/api/app/user/me");
        assertThat(mapper.writeValueAsString(u)).contains("\"phone\":\"19861215659\"");

        RequestContextHolder.resetRequestAttributes();
        assertThat(mapper.writeValueAsString(u)).contains("\"phone\":\"19861215659\"");
    }

    @Test
    void nullPhoneStaysNull() {
        request("/api/admin/app-users");
        assertThat(mapper.writeValueAsString(new UserBrief(1L, null, "x"))).contains("\"phone\":null");
    }

    @Test
    void maskRule() {
        assertThat(PhoneMask.mask("19861215659")).isEqualTo("198****5659");
        assertThat(PhoneMask.mask(" 13800138000 ")).isEqualTo("138****8000");
        assertThat(PhoneMask.mask("12345")).isEqualTo("12345");
        assertThat(PhoneMask.mask(null)).isNull();
    }
}
