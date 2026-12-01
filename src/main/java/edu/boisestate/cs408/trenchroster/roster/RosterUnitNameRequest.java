package edu.boisestate.cs408.trenchroster.roster;

import jakarta.validation.constraints.NotNull;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;
import java.util.Map;

public record RosterUnitNameRequest(@NotNull @JsonDeserialize(using=Text.class) String customName) {
    static String normalize(String value) {
        if(value==null || value.length()>120 || value.codePoints().anyMatch(Character::isISOControl))
            throw new RosterService.InvalidRoster("Use a unit name of at most 120 characters without control characters.",Map.of("customName","Enter a valid unit name."));
        value=value.strip();
        return value.isEmpty() ? null : value;
    }

    public static class Text extends ValueDeserializer<String> {
        @Override public String deserialize(JsonParser parser,DeserializationContext context) {
            if(!parser.hasToken(JsonToken.VALUE_STRING)) return (String)context.handleUnexpectedToken(String.class,parser);
            return parser.getString();
        }
    }
}
