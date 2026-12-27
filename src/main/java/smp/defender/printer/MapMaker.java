package smp.defender.printer;

import com.loohp.imageframe.ImageFrame;
import com.loohp.imageframe.objectholders.*;
import com.loohp.imageframe.utils.MapUtils;
import java.nio.file.Path;
import java.util.UUID;
import org.bukkit.inventory.ItemStack;
import org.bukkit.map.MapView;

/** The only class that talks to ImageFrame. */
final class MapMaker implements Wall.Maps {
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

    /** The number that ImageFrame knows the picture by, also after a restart. */
    static int number(Object map) { return ((ImageMap) map).getImageIndex(); }

    @Override public ItemStack part(int image, int col, int row) {
        ImageMap map = ImageFrame.imageMapManager.getFromImageId(image);
        return map == null || col >= map.getWidth() || row >= map.getHeight() ? null : map.getMap(col, row, ImageFrame.mapItemFormat);
    }

    @Override public boolean isPicture(ItemStack map) {
        MapView view = MapUtils.getItemMapView(map);
        return view != null && ImageFrame.imageMapManager.getFromMapView(view) != null;
    }
}
