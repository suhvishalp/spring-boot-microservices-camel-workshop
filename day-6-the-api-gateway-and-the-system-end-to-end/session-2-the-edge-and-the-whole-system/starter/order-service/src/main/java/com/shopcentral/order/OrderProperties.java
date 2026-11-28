package com.shopcentral.order;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code shopcentral.order.*}
 *
 * @param dailyLimit how many orders one e-mail address may place within 24 hours
 */
@ConfigurationProperties("shopcentral.order")
@Validated
public record OrderProperties(@DefaultValue("25") @Min(1) int dailyLimit) {
}
