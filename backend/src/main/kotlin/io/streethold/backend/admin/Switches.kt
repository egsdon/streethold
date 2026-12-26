package io.streethold.backend.admin

import io.streethold.backend.common.ApiException
import io.streethold.contracts.api.error.ErrorCodes
import org.springframework.http.HttpStatus
import io.streethold.contracts.api.admin.Switch
import jakarta.annotation.PostConstruct
import java.util.concurrent.ConcurrentHashMap
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** In memory after the first look: one server. */
@Component
class Switches(private val jdbc: JdbcClient) {
    private val set = ConcurrentHashMap<Switch, Boolean>()

    @PostConstruct
    fun load() {
        jdbc.sql("select name, is_on from server_switch").query { rs, _ -> rs.getString("name") to rs.getBoolean("is_on") }.list()
            .forEach { (name, on) -> Switch.entries.firstOrNull { it.name == name }?.let { set[it] = on } }
    }

    /** What an admin chose, or null: then the server's own setting counts. */
    fun of(switch: Switch): Boolean? = set[switch]

    /** Throws while new pictures are turned off. */
    fun askPictures() {
        if (of(Switch.PICTURES) == false) throw ApiException(HttpStatus.CONFLICT, ErrorCodes.INVALID_STATE, "Pictures are turned off for now")
    }

    fun turn(switch: Switch, on: Boolean) {
        jdbc.sql("insert into server_switch (name, is_on) values (:n, :on) on conflict (name) do update set is_on = excluded.is_on").param("n", switch.name).param("on", on).update()
        set[switch] = on
    }
}
