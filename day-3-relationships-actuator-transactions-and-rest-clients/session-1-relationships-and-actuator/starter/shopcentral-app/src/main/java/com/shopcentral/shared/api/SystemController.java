package com.shopcentral.shared.api;

import com.shopcentral.shared.infrastructure.DatabaseInfo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What the application can say about its surroundings.
 *
 * <p>TODO(lab-4.7): delete this class and {@code DatabaseInfo}; the health indicator {@code serviceDatabase}
 * answers the same question under {@code /actuator/health}.
 */
@RestController
@RequestMapping("/api/system")
public class SystemController {

    private final DatabaseInfo database;

    public SystemController(DatabaseInfo database) {
        this.database = database;
    }

    @GetMapping("/database")
    public DatabaseInfo.Summary database() {
        return database.summary();
    }
}
