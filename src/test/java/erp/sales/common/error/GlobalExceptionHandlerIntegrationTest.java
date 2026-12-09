package erp.sales.common.error;

import erp.sales.support.TestTokens;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class GlobalExceptionHandlerIntegrationTest {

    @Autowired
    WebApplicationContext context;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_MANAGER")))
                .build();
    }

    @Test
    @DisplayName("성공하면 success=true, data, error=null 형식으로 응답한다")
    void success() throws Exception {
        mockMvc.perform(post("/api/test/echo").contentType(MediaType.APPLICATION_JSON).content("{\"value\":\"hello\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").value("hello"))
                .andExpect(jsonPath("$.error").value(nullValue()));
    }

    @Test
    @DisplayName("요청 값 검증에 실패하면 400과 INVALID_REQUEST를 반환한다")
    void validationFailed() throws Exception {
        mockMvc.perform(post("/api/test/echo").contentType(MediaType.APPLICATION_JSON).content("{\"value\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("JSON 형식이 깨진 본문이면 400과 INVALID_REQUEST를 반환한다")
    void malformedJson() throws Exception {
        mockMvc.perform(post("/api/test/echo").contentType(MediaType.APPLICATION_JSON).content("{\"value\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("지원하지 않는 Content-Type이면 415와 UNSUPPORTED_MEDIA_TYPE을 반환한다")
    void unsupportedMediaType() throws Exception {
        mockMvc.perform(post("/api/test/echo").contentType(MediaType.TEXT_PLAIN).content("{\"value\":\"hello\"}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    @DisplayName("지원하지 않는 HTTP 메서드면 405와 METHOD_NOT_ALLOWED, 허용 메서드를 반환한다")
    void methodNotAllowed() throws Exception {
        mockMvc.perform(delete("/api/test/echo"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("POST")))
                .andExpect(jsonPath("$.error.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    @DisplayName("없는 경로면 404와 RESOURCE_NOT_FOUND를 반환한다")
    void resourceNotFound() throws Exception {
        mockMvc.perform(get("/api/test/none"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    @DisplayName("예상하지 못한 오류는 500과 INTERNAL_ERROR를 반환하고 내부 메시지를 숨긴다")
    void unexpectedError() throws Exception {
        mockMvc.perform(get("/api/test/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.error.message").value("서버 오류가 발생했습니다."));
    }
}