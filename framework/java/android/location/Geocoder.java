package android.location;

import android.content.Context;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class Geocoder {
    public Geocoder(Context context) {}
    public Geocoder(Context context, Locale locale) {}
    public static boolean isPresent() { return true; }
    public List<Address> getFromLocation(double latitude, double longitude, int maxResults) throws IOException {
        return Collections.emptyList();
    }
    public List<Address> getFromLocationName(String locationName, int maxResults) throws IOException {
        return Collections.emptyList();
    }
}
