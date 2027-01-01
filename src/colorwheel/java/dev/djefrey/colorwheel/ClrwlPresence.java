package dev.djefrey.colorwheel;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

//? if fabric {
/*import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
*///?} else {
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.LoadingModList;
//?}

/**
 * Whether the bundled Colorwheel runs at all: only on a client with a new enough Iris, without the other bridge, and not
 * switched off with {@code -Dgemrender.colorwheel=false}, for an Iris its mixins no longer fit. Otherwise no mixin of
 * it is applied and its entrypoints do nothing, so the game runs as if it were absent. Loads no Minecraft class, since
 * the mixin plugin asks first.
 */
public final class ClrwlPresence
{
    private static final Logger LOGGER = LoggerFactory.getLogger("colorwheel");
    private static final Pattern VERSION = Pattern.compile("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?");
    // The oldest tested; upstream declares 1.10.7.
    private static final int[] MIN_IRIS = {1, 10, 8};

    private static final boolean ACTIVE = detect();

    private ClrwlPresence()
    {
    }

    public static boolean active()
    {
        return ACTIVE;
    }

    private static boolean detect()
    {
        if (!isClient())
        {
            return false;
        }

        String iris = version("iris");

        if (iris == null)
        {
            return false;
        }

        if (olderThan(iris, MIN_IRIS))
        {
            LOGGER.warn("Colorwheel needs Iris 1.10.8 or newer, found {}: disabled", iris);
            return false;
        }

        if (version("irisflw") != null)
        {
            LOGGER.warn("Iris Flywheel Compat is installed: Colorwheel disabled");
            return false;
        }

        if ("false".equalsIgnoreCase(System.getProperty("gemrender.colorwheel")))
        {
            LOGGER.warn("Colorwheel disabled by -Dgemrender.colorwheel=false");
            return false;
        }

        // Logged before the mixins apply, so a crash report from an untried Iris names the way out.
        LOGGER.info("Colorwheel enabled for Iris {}; -Dgemrender.colorwheel=false turns it off", iris);
        return true;
    }

    private static boolean olderThan(String version, int[] floor)
    {
        Matcher matcher = VERSION.matcher(version);

        if (!matcher.find())
        {
            return false;
        }

        for (int i = 0; i < floor.length; i++)
        {
            String group = matcher.group(i + 1);
            int part = group == null ? 0 : Integer.parseInt(group);

            if (part != floor[i])
            {
                return part < floor[i];
            }
        }

        return false;
    }

    private static boolean isClient()
    {
        //? if fabric {
        /*return FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;
        *///?} else {
        return FMLEnvironment.getDist() == Dist.CLIENT;
        //?}
    }

    private static String version(String modId)
    {
        //? if fabric {
        /*return FabricLoader.getInstance().getModContainer(modId)
                .map(mod -> mod.getMetadata().getVersion().getFriendlyString())
                .orElse(null);
        *///?} else {
        var file = LoadingModList.get().getModFileById(modId);
        // versionString is the file's first mod; iris and irisflw lead their own jars.
        return file == null ? null : file.versionString();
        //?}
    }
}
