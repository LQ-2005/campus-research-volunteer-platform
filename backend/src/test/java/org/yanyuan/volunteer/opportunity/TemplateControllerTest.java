package org.yanyuan.volunteer.opportunity;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.yanyuan.volunteer.opportunity.controller.TemplateController;
import org.yanyuan.volunteer.opportunity.service.TemplateService;

@WebMvcTest(TemplateController.class)
class TemplateControllerTest {
    private static final String PATH = "/api/v1/opportunity-templates/RESEARCH";
    @Autowired MockMvc mvc;
    @MockitoBean TemplateService templates;
    private final Cookie session = new Cookie("YY_SESSION", "session");

    @Test
    void unavailableTemplateIsNotFound() throws Exception {
        when(templates.getTemplate("session", "RESEARCH")).thenThrow(new TemplateService.TemplateNotFoundException());
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void internalErrorDoesNotExposeExceptionMessage() throws Exception {
        when(templates.getTemplate("session", "RESEARCH")).thenThrow(new IllegalStateException("internal details"));
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("模板查询失败，请稍后重试"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }
}
