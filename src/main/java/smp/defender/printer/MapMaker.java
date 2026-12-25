package smp.defender.printer;

import com.loohp.imageframe.ImageFrame;
import com.loohp.imageframe.objectholders.*;
import java.nio.file.Path;
import java.util.UUID;
import org.bukkit.entity.Player;

/** The only class that talks to ImageFrame. */
final class MapMaker {
    static String name(Path file, int size) {
        return Pictures.name(file) + "_" + size + "x" + size + "_" + Long.toString(file.toFile().lastModified() / 1000 % 1679616, 36);
    }

    /** Makes the maps, or finds the ones made earlier. Blocks, so never call it on the main thread. */
    static Object make(UUID owner, String name, Path file, int size) throws Exception {
        ImageMapManager manager = ImageFrame.imageMapManager;
        ImageMap old = manager.getFromCreator(owner, name);
        if (old != null) return old;
        if (!file.toFile().isFile()) throw new java.io.FileNotFoundException("The picture was deleted");
        var info = new URLImageMapCreateInfo(manager, name, file.toUri().toURL().toString(), size, size, DitheringType.FLOYD_STEINBERG, owner);
        ImageMap map = file.toString().endsWith(".gif")
            ? ImageMapLoaders.URL_ANIMATED_IMAGE_MAP_LOADER.create(info).get() : ImageMapLoaders.URL_STATIC_IMAGE_MAP_LOADER.create(info).get();
        manager.addMap(map);
        return map;
    }

    static void give(Object map, Player p, int size) {
        if (size == 1) ((ImageMap) map).giveMaps(p, ImageFrame.mapItemFormat);
        else ImageFrame.combinedMapItemHandler.giveCombinedMap((ImageMap) map, p);
    }
}
