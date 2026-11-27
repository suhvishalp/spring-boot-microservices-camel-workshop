package com.shopcentral.shared.infrastructure;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;

/**
 * A bean post-processor: the container shows it every bean, once before the bean's own initialisation callbacks
 * and once after. This one only watches: it notes the order in which ShopCentral's beans became ready.
 * Set the logger {@code com.shopcentral.shared.infrastructure} to DEBUG to see the order at start-up.
 */
// TODO(lab-5.5): @Component
public class BeanInitializationLogger implements BeanPostProcessor {

    private static final Logger log = LoggerFactory.getLogger(BeanInitializationLogger.class);

    private final List<String> initialised = new CopyOnWriteArrayList<>();

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean.getClass().getName().startsWith("com.shopcentral")) {
            initialised.add(beanName);
            log.debug("{}. {} is ready ({})", initialised.size(), beanName, bean.getClass().getSimpleName());
        }
        return bean;
    }

    /** The names of ShopCentral's beans, in the order they finished initialising. */
    public List<String> initialised() {
        return List.copyOf(initialised);
    }
}
