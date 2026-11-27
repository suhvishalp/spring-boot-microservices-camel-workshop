package com.shopcentral.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shopcentral.shared.api.ApiExceptionHandler;
import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** D2-S1 Lab 4 · validation, and one error contract with {@code ProblemDetail}. */
@Disabled("enable in Lab 4")
@ShopCentralTest
class ErrorContractTest {

    static final String TYPES = "https://api.shopcentral.example/problems/";

    @Autowired
    MockMvc mvc;

    @Test
    void aBodyThatBreaksTheConstraintsIs400WithOneEntryPerField() throws Exception {
        ResultActions answer = mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content("""
                {"key": "Not A Key", "name": "", "brand": "Hearth", "categoryKey": "home"}"""));

        isAProblem(answer, 400, "validation", "Validation failed", "/api/products")
                .andExpect(jsonPath("$.detail").value("3 fields are not valid"))
                .andExpect(jsonPath("$.errors.length()").value(3))
                .andExpect(jsonPath("$.errors[0].field").value("key"))
                .andExpect(jsonPath("$.errors[0].message").value("must be lower-case words joined by hyphens"))
                .andExpect(jsonPath("$.errors[1].field").value("name"))
                .andExpect(jsonPath("$.errors[1].message").value("must not be blank"))
                .andExpect(jsonPath("$.errors[2].field").value("status"))
                .andExpect(jsonPath("$.errors[2].message").value("must not be null"));
    }

    @Test
    void nestedObjectsAreValidatedAndNamedByTheirPath() throws Exception {
        ResultActions answer = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
                {"storeKey": "in", "email": "not-an-email", "lines": [{"sku": "KURTA-M", "quantity": 0}]}"""));

        isAProblem(answer, 400, "validation", "Validation failed", "/api/orders")
                .andExpect(jsonPath("$.errors[0].field").value("email"))
                .andExpect(jsonPath("$.errors[1].field").value("lines[0].quantity"))
                .andExpect(jsonPath("$.errors[1].message").value("must be greater than or equal to 1"));
    }

    @Test
    void aRequestParameterThatBreaksAConstraintHasTheSameShape() throws Exception {
        ResultActions answer = mvc.perform(get("/api/products?size=0"));

        isAProblem(answer, 400, "validation", "Validation failed", "/api/products")
                .andExpect(jsonPath("$.errors[0].field").value("size"))
                .andExpect(jsonPath("$.errors[0].message").value("must be greater than or equal to 1"));
    }

    @Test
    void ourOwnExceptionsFollowTheContract() throws Exception {
        isAProblem(mvc.perform(get("/api/products/no-such-product")), 404, "not-found", "Not Found",
                "/api/products/no-such-product")
                .andExpect(jsonPath("$.detail").value("Product 'no-such-product' was not found"));

        isAProblem(mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content("""
                {"key": "cotton-kurta", "name": "Cotton Kurta", "brand": "Aarna", "categoryKey": "women",
                 "status": "PUBLISHED"}""")), 409, "conflict", "Conflict", "/api/products");
    }

    @Test
    void springMvcsOwnErrorsFollowTheSameContract() throws Exception {
        isAProblem(mvc.perform(get("/api/nothing-here")), 404, "not-found", "Not Found", "/api/nothing-here");
        isAProblem(mvc.perform(delete("/api/stores")), 405, "method-not-allowed", "Method Not Allowed",
                "/api/stores");
        isAProblem(mvc.perform(post("/api/products").contentType(MediaType.TEXT_PLAIN).content("a lamp")), 415,
                "unsupported-media-type", "Unsupported Media Type", "/api/products");
        isAProblem(mvc.perform(get("/api/pricing/prices/KURTA-M")), 400, "bad-request", "Bad Request",
                "/api/pricing/prices/KURTA-M")
                .andExpect(jsonPath("$.detail").value("Required parameter 'currency' is not present."));
        isAProblem(mvc.perform(get("/api/products?status=SOLD")), 400, "bad-request", "Bad Request",
                "/api/products");
    }

    @Test
    void aBodyThatIsNotJsonIs400AndTheParsersWordsStayInside() throws Exception {
        ResultActions answer = mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                .content("{ this is not JSON"));

        isAProblem(answer, 400, "malformed-body", "Bad Request", "/api/products")
                .andExpect(jsonPath("$.detail").value("The request body is missing or is not valid JSON for this route"))
                .andExpect(content().string(not(containsString("jackson"))));
    }

    @Test
    void theRequestIdOfTheStarterIsPartOfEveryProblem() throws Exception {
        // MockMvc runs the application's servlet filters, the starter's RequestIdFilter among them.
        mvc.perform(get("/api/products/no-such-product").header("X-Request-Id", "contract-test-1"))
                .andExpect(jsonPath("$.requestId").value("contract-test-1"));
    }

    /** A controller that fails in a way nobody planned for. Not a bean: only this test knows it. */
    @RestController
    static class Broken {
        @GetMapping("/broken")
        String broken() {
            throw new IllegalStateException("jdbc:mysql://db.internal:3306/catalog refused the connection");
        }
    }

    @Test
    void anUnexpectedFailureIs500AndTellsTheCallerNothingAboutTheInside() throws Exception {
        // Spring Boot's test support keeps classes nested in a test out of the application's scan.
        mvc.perform(get("/broken")).andExpect(status().isNotFound());

        MockMvc standalone = MockMvcBuilders.standaloneSetup(new Broken())
                .setControllerAdvice(new ApiExceptionHandler()).build();

        standalone.perform(get("/broken"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(TYPES + "internal-error"))
                .andExpect(jsonPath("$.detail").value("Something went wrong on our side"))
                .andExpect(content().string(not(containsString("jdbc"))));
    }

    /** The members every problem has, whoever raised it. */
    private static ResultActions isAProblem(ResultActions answer, int status, String type, String title,
                                            String instance) throws Exception {
        return answer.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(TYPES + type))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(jsonPath("$.instance").value(instance))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }
}
