package com.shopcentral.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.handler;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shopcentral.catalog.feed.api.SupplierFeedController;
import com.shopcentral.catalog.store.api.StoreController;
import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * D2-S1 Lab 1 · Spring MVC under REST: {@code DispatcherServlet}, handler mapping, message converters,
 * {@code @RestController}, {@code @RequestBody}, {@code @ResponseBody}.
 */
@Disabled("enable in Lab 1")
@ShopCentralTest
class MvcMachineryTest {

    static final String FEED = """
            [{"productKey": "mvc-test-jumper", "name": "Wool Jumper", "brand": "Northfield", "categoryKey": "men",
              "sku": "MVC-JUMPER-M", "variantName": "Size M"},
             {"productKey": "mvc-test-chair", "name": "Garden Chair", "brand": "Northfield",
              "categoryKey": "garden", "sku": "MVC-CHAIR-1", "variantName": "Oak"}]""";

    @Autowired
    MockMvc mvc;
    @Autowired
    ApplicationContext context;

    @Test
    void oneServletReceivesEveryRequest() {
        assertThat(context.getBeansOfType(DispatcherServlet.class)).containsOnlyKeys("dispatcherServlet");
    }

    @Test
    void theHandlerMappingKnowsWhichMethodAnswersWhichRequest() throws Exception {
        RequestMappingHandlerMapping mapping =
                context.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
        assertThat(mapping.getHandlerMethods().keySet().toString())
                .contains("{GET [/api/stores/{key}]}", "{POST [/api/supplier-feeds/{supplier}]}");

        mvc.perform(get("/api/stores/in"))
                .andExpect(handler().handlerType(StoreController.class))
                .andExpect(handler().methodName("get"));
    }

    @Test
    void restControllerIsControllerPlusResponseBody() {
        assertThat(RestController.class.isAnnotationPresent(Controller.class)).isTrue();
        assertThat(RestController.class.isAnnotationPresent(ResponseBody.class)).isTrue();
        assertThat(AnnotatedElementUtils.hasAnnotation(SupplierFeedController.class, ResponseBody.class)).isTrue();
    }

    @Test
    void aMessageConverterReadsTheRequestBodyAndWritesTheReturnValue() throws Exception {
        assertThat(context.getBean(RequestMappingHandlerAdapter.class).getMessageConverters())
                .anySatisfy(converter -> assertThat(converter.getClass().getSimpleName())
                        .isEqualTo("JacksonJsonHttpMessageConverter"));
        try {
            mvc.perform(post("/api/supplier-feeds/northfield").contentType(MediaType.APPLICATION_JSON).content(FEED))
                    .andExpect(status().isOk())
                    .andExpect(handler().handlerType(SupplierFeedController.class))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.supplier").value("northfield"))
                    .andExpect(jsonPath("$.received").value(2))
                    .andExpect(jsonPath("$.created").value(1))
                    .andExpect(jsonPath("$.rejected[0]").value("Item 2: category 'garden' does not exist"));
        } finally {
            mvc.perform(delete("/api/products/mvc-test-jumper"));
        }
    }

    @Test
    void aBodyNoConverterCanReadIs415AndAnAnswerNoConverterCanWriteIs406() throws Exception {
        mvc.perform(post("/api/supplier-feeds/northfield").contentType(MediaType.TEXT_PLAIN).content("sku;name"))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(get("/api/stores").accept(MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable());
    }
}
