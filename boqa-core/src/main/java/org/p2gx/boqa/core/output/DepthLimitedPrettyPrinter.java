package org.p2gx.boqa.core.output;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;

import java.io.IOException;

/**
 * Pretty printer that indents JSON only down to a given nesting depth.
 * <p>
 * Every object or array opened at a depth up to {@code maxDepth} gets one line per entry, indented as by
 * Jackson's default pretty printer. Everything nested deeper is written on the line of its enclosing entry.
 * The depth counts each opened object or array, starting with 1 for the outermost one.
 */
final class DepthLimitedPrettyPrinter extends DefaultPrettyPrinter {

    private final int maxDepth;

    DepthLimitedPrettyPrinter(int maxDepth) {
        this.maxDepth = maxDepth;
        Indenter depthLimitedIndenter = new DefaultIndenter() {
            @Override
            public void writeIndentation(JsonGenerator generator, int depth) throws IOException {
                // Line break and indentation only down to maxDepth
                if (depth <= DepthLimitedPrettyPrinter.this.maxDepth) {
                    super.writeIndentation(generator, depth);
                }
            }
        };
        indentObjectsWith(depthLimitedIndenter);
        indentArraysWith(depthLimitedIndenter);
    }

    /**
     * Jackson creates a new printer for every value it writes; this keeps the depth limit.
     */
    @Override
    public DefaultPrettyPrinter createInstance() {
        return new DepthLimitedPrettyPrinter(maxDepth);
    }

    @Override
    public void writeEndObject(JsonGenerator generator, int entryCount) throws IOException {
        if (_nesting > maxDepth) {
            // Close a deeply nested object on the same line
            --_nesting;
            generator.writeRaw('}');
        } else {
            super.writeEndObject(generator, entryCount);
        }
    }

    @Override
    public void writeEndArray(JsonGenerator generator, int valueCount) throws IOException {
        if (_nesting > maxDepth) {
            // Close a deeply nested array on the same line
            --_nesting;
            generator.writeRaw(']');
        } else {
            super.writeEndArray(generator, valueCount);
        }
    }
}
