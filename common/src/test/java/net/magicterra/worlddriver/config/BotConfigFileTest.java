package net.magicterra.worlddriver.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BotConfigFileTest {

    @Test
    void renamedSettingIsReportedAndItsShadowIsNot() {
        Properties props = new Properties();
        props.setProperty("autoHeal", "true");
        props.setProperty("autoHeal.default", "false");
        props.setProperty("walkerDebug", "true");
        props.setProperty("walkerDebug.default", "false");
        assertEquals(Set.of("walkerDebug", "walkerDebug.default"), BotConfigFile.unknownKeys(props));
    }
}
