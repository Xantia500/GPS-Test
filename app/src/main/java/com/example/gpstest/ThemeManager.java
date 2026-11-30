package com.example.gpstest;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import androidx.appcompat.app.AppCompatDelegate;

/**
 * Centralise les trois modes d'affichage jour/nuit de GPS-Test.
 *
 * La préférence est persistée indépendamment du mécanisme de rendu.
 * AppCompatDelegate propage le mode aux hôtes AppCompat et gère les
 * recréations de ressources nécessaires. Les activités GNSS/GPX sont
 * recréées comme écrans, mais le foreground service de suivi est un
 * composant distinct : le changement de thème ne l'arrête pas.
 *
 * Toutes les activités qui appellent applyTo() doivent étendre
 * AppCompatActivity afin de partager le même contrat DayNight.
 */
public final class ThemeManager {

    private ThemeManager() { }

    /** Alias : la logique pure vit dans ThemeMode (testée hors appareil). */
    public static final class Mode {
        public static final ThemeMode.Mode SYSTEM = ThemeMode.Mode.SYSTEM;
        public static final ThemeMode.Mode LIGHT  = ThemeMode.Mode.LIGHT;
        public static final ThemeMode.Mode DARK   = ThemeMode.Mode.DARK;
        private Mode() { }
    }

    /** Mode persisté (défaut : suivre le téléphone). */
    public static ThemeMode.Mode read(Context ctx) {
        return ThemeMode.Mode.fromId(Prefs.readThemeMode(ctx));
    }

    public static void write(Context ctx, ThemeMode.Mode m) {
        Prefs.writeThemeMode(ctx, (m == null ? ThemeMode.Mode.SYSTEM : m).id);
    }

    /**
     * Applique le mode global via AppCompat DayNight.
     *
     * AppCompatDelegate gère les changements de configuration et recrée les
     * hôtes AppCompat lorsque cela est nécessaire. Le service GNSS reste un
     * composant distinct : il n'est pas recréé par un changement de thème.
     * Les activités qui appellent cette méthode doivent étendre
     * AppCompatActivity afin de participer au même contrat DayNight.
     *
     * @return true si le mode global a effectivement changé.
     */
    public static boolean applyTo(Context ctx, ThemeMode.Mode m) {
        if (m == null) m = ThemeMode.Mode.SYSTEM;

        final int wanted;
        switch (m) {
            case LIGHT:
                wanted = AppCompatDelegate.MODE_NIGHT_NO;
                break;
            case DARK:
                wanted = AppCompatDelegate.MODE_NIGHT_YES;
                break;
            case SYSTEM:
            default:
                wanted = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
                break;
        }

        if (AppCompatDelegate.getDefaultNightMode() == wanted) return false;
        AppCompatDelegate.setDefaultNightMode(wanted);
        return true;
    }

    /**
     * Vrai si l'interface est ACTUELLEMENT en mode sombre.
     *
     * Utilisé par les vues qui dessinent au Canvas : elles n'ont pas de
     * layout, donc pas d'accès à @color. Encore une fois, on lit l'état
     * réel plutôt que de le dupliquer.
     */
    public static boolean isNight(Context ctx) {
        int mask = ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Couleur d'une ressource, avec repli si elle n'existe pas.
     *
     * Utile aux vues dessinées (SkyView, SevenSegmentView) qui n'ont pas de
     * ColorStateList. On ne lève jamais : une vue custom qui plante parce
     * qu'une couleur manque serait un crash sur un écran d'affichage.
     */
    public static int color(Context ctx, int resId, int fallback) {
        try {
            return (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                    ? ctx.getResources().getColor(resId, ctx.getTheme())
                    : ctx.getResources().getColor(resId);
        } catch (Exception e) {
            return fallback;
        }
    }
}
