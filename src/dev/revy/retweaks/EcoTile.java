package dev.revy.retweaks;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public class EcoTile extends TileService {
    @Override
    public void onStartListening() {
        refresh();
    }

    @Override
    public void onClick() {
        try {
            Tweaks.setEco(this, !Tweaks.eco(this));
        } catch (SecurityException e) {
            // permission not granted over ADB yet
        }
        refresh();
    }

    private void refresh() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean on = Tweaks.eco(this);
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setSubtitle(getString(on ? R.string.on : R.string.off));
        t.updateTile();
    }
}
