package com.f0x1d.logfox.core.mcp

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/**
 * Tiny builder for the subset of JSON-Schema that MCP tool inputs need.
 *
 * Keeping this local instead of pulling a schema generator keeps the module a
 * plain JVM module without extra dependencies, which in turn keeps it unit
 * testable on the JVM.
 */
object McpSchemas {

    fun emptyObject(): JsonObject = JsonObject().apply {
        addProperty("type", "object")
        add("properties", JsonObject())
        addProperty("additionalProperties", false)
    }

    class ObjectSchemaBuilder internal constructor() {
        private val properties = JsonObject()
        private val required = JsonArray()

        fun string(
            name: String,
            description: String,
            required: Boolean = false,
            enum: List<String>? = null,
            default: String? = null,
        ): ObjectSchemaBuilder = apply {
            properties.add(name, JsonObject().apply {
                addProperty("type", "string")
                addProperty("description", description)
                enum?.let { values ->
                    add("enum", JsonArray().apply { values.forEach(::add) })
                }
                default?.let { addProperty("default", it) }
            })
            if (required) this.required.add(name)
        }

        fun integer(
            name: String,
            description: String,
            required: Boolean = false,
            minimum: Int? = null,
            maximum: Int? = null,
            default: Int? = null,
        ): ObjectSchemaBuilder = apply {
            properties.add(name, JsonObject().apply {
                addProperty("type", "integer")
                addProperty("description", description)
                minimum?.let { addProperty("minimum", it) }
                maximum?.let { addProperty("maximum", it) }
                default?.let { addProperty("default", it) }
            })
            if (required) this.required.add(name)
        }

        fun number(
            name: String,
            description: String,
            required: Boolean = false,
            default: Double? = null,
        ): ObjectSchemaBuilder = apply {
            properties.add(name, JsonObject().apply {
                addProperty("type", "number")
                addProperty("description", description)
                default?.let { addProperty("default", it) }
            })
            if (required) this.required.add(name)
        }

        fun boolean(
            name: String,
            description: String,
            required: Boolean = false,
            default: Boolean? = null,
        ): ObjectSchemaBuilder = apply {
            properties.add(name, JsonObject().apply {
                addProperty("type", "boolean")
                addProperty("description", description)
                default?.let { addProperty("default", it) }
            })
            if (required) this.required.add(name)
        }

        fun array(
            name: String,
            description: String,
            itemsType: String = "string",
            required: Boolean = false,
        ): ObjectSchemaBuilder = apply {
            properties.add(name, JsonObject().apply {
                addProperty("type", "array")
                addProperty("description", description)
                add("items", JsonObject().apply { addProperty("type", itemsType) })
            })
            if (required) this.required.add(name)
        }

        fun build(): JsonObject = JsonObject().apply {
            addProperty("type", "object")
            add("properties", properties)
            if (required.size() > 0) add("required", required)
            addProperty("additionalProperties", false)
        }
    }

    fun objectSchema(block: ObjectSchemaBuilder.() -> Unit): JsonObject =
        ObjectSchemaBuilder().apply(block).build()
}
