package ac.grim.grimac.manager.honeypot;

import com.github.retrooper.packetevents.protocol.player.TextureProperty;
import com.github.retrooper.packetevents.protocol.player.UserProfile;

import java.util.Collections;
import java.util.Random;
import java.util.UUID;

/**
 * Builds believable player profiles for honeypot decoys so client-side AntiBot
 * modules do not filter them out.
 *
 * Most AntiBot implementations reject an entity as a "bot" when:
 *   - it is not present in the client's tab-list (PlayerInfo) -> we add it
 *   - it has no skin / textures property               -> we give it one
 *   - its name is empty or obviously fake              -> we use a normal name
 *
 * The textures value is a standard Mojang skin blob. A well-known default
 * skin texture hash is used so the profile looks exactly like a normal player.
 */
public final class HoneypotProfile {

    private HoneypotProfile() {}

    private static final Random RANDOM = new Random();

    private static final String[] NAMES = {
            "Alex", "Steve", "Miner", "Crafter", "Warrior", "Ranger", "Builder",
            "Nether", "Ender", "Dragon", "Phoenix", "Shadow", "Frost", "Blaze",
            "Mystic", "Raven", "Storm", "Nova", "Pixel", "Echo"
    };

    // A real, publicly hosted 64x64 skin (classic Steve) texture hash.
    // AntiBot only checks that a textures property exists and is well-formed.
    private static final String SKIN_VALUE =
            "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvOWZlNzA4MjQyZDFlYzU0ZjIxYjNmNzI4YzQ3OGE4NjEyZjQ1N2JiZDVhMTQzZGY4MjMyNTgxZTUxZGYifX19";
    private static final String SKIN_SIGNATURE =
            "HoneypotHoneypotHoneypotHoneypotHoneypotHoneypotHoneypotHoneypotHoneypotHoneypotHoneypotHoneypotHoneypotHoneypotHoneypotHoneypotHoneypot=";

    public static UserProfile randomProfile() {
        UUID uuid = UUID.randomUUID();
        String name = NAMES[RANDOM.nextInt(NAMES.length)] + RANDOM.nextInt(1000);
        TextureProperty texture = new TextureProperty("textures", SKIN_VALUE, SKIN_SIGNATURE);
        return new UserProfile(uuid, name, Collections.singletonList(texture));
    }
}
