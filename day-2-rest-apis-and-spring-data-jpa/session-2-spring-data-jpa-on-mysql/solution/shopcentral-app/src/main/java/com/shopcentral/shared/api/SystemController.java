package com.shopcentral.shared.api;

import com.shopcentral.shared.infrastructure.DatabaseInfo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What the application can say about its surroundings. */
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
