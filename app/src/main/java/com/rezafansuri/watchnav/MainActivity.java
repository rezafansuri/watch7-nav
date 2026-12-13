package com.rezafansuri.watchnav;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import org.json.JSONArray;
import org.json.JSONObject;
import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity implements LocationListener {

    private MapView map;
    private TextView tvInstruction, tvEtaDistance;
    private Button btnVoice;

    private LocationManager locationManager;
    private GeoPoint currentPoint = new GeoPoint(2.1558, 117.4931); // Default koordinat awal
    private GeoPoint destPoint = null;
    private Marker userMarker, destMarker;
    private Polyline routeLine;

    private TextToSpeech tts;
    private SpeechRecognizer speechRecognizer;

    private static class RouteStep {
        GeoPoint point;
        String instruction;
        boolean spoken = false;
    }

    private final List<RouteStep> routeSteps = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Configuration.getInstance().load(this, PreferenceManager.getDefaultSharedPreferences(this));
        Configuration.getInstance().setUserAgentValue(getPackageName());

        setContentView(R.layout.activity_main);

        map = findViewById(R.id.map);
        tvInstruction = findViewById(R.id.tvInstruction);
        tvEtaDistance = findViewById(R.id.tvEtaDistance);
        btnVoice = findViewById(R.id.btnVoice);

        setupMap();
        setupTTS();
        setupSpeechRecognizer();
        checkPermissions();

        btnVoice.setOnClickListener(v -> startVoiceCommand());
    }

    private void setupMap() {
        map.setTileSource(TileSourceFactory.MAPNIK);
        map.setMultiTouchControls(true);
        map.setUseDataConnection(true); // Otomatis pakai cache lokal saat offline
        map.getController().setZoom(16.0);
        map.getController().setCenter(currentPoint);

        userMarker = new Marker(map);
        userMarker.setPosition(currentPoint);
        userMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
        userMarker.setTitle("Posisi Saya");
        map.getOverlays().add(userMarker);
    }

    private void setupTTS() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                tts.setLanguage(new Locale("id", "ID"));
            }
        });
    }

    private void speak(String text) {
        if (tts != null) {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "NAV_ID");
        }
    }

    private void setupSpeechRecognizer() {
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {
                tvInstruction.setText("Mendengarkan...");
            }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {
                tvInstruction.setText("Memproses tujuan...");
            }
            @Override public void onError(int error) {
                tvInstruction.setText("Ulangi perintah suara");
            }
            @Override public void onResults(Bundle results) {
                ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    processVoiceQuery(matches.get(0));
                }
            }
            @Override public void onPartialResults(Bundle partialResults) {}
            @Override public void onEvent(int eventType, Bundle params) {}
        });
    }

    private void startVoiceCommand() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID");
        speechRecognizer.startListening(intent);
    }

    private void processVoiceQuery(String rawText) {
        String lower = rawText.toLowerCase(Locale.ROOT);
        // Bersihkan frasa perintah umum
        String destination = lower
                .replace("tolong tunjukkan arah ke", "")
                .replace("tolong tunjukan arah ke", "")
                .replace("tunjukkan arah ke", "")
                .replace("tunjukan arah ke", "")
                .replace("arahkan ke", "")
                .replace("pergi ke", "")
                .replace("navigasi ke", "")
                .trim();

        if (destination.isEmpty()) destination = rawText;

        tvInstruction.setText("Mencari: " + destination);
        speak("Mencari rute tercepat ke " + destination);
        searchAndRoute(destination);
    }

    private void searchAndRoute(String query) {
        new Thread(() -> {
            try {
                // 1. Cari koordinat tujuan via Nominatim OSM
                String encoded = URLEncoder.encode(query, "UTF-8");
                String geoUrl = "https://nominatim.openstreetmap.org/search?q=" + encoded + "&format=json&limit=1";
                JSONArray geoArr = new JSONArray(httpGet(geoUrl));

                if (geoArr.length() == 0) {
                    runOnUiThread(() -> {
                        tvInstruction.setText("Lokasi tidak ditemukan");
                        speak("Maaf, lokasi tidak ditemukan.");
                    });
                    return;
                }

                JSONObject place = geoArr.getJSONObject(0);
                double destLat = place.getDouble("lat");
                double destLon = place.getDouble("lon");
                destPoint = new GeoPoint(destLat, destLon);

                // 2. Hitung rute tercepat via OSRM
                String osrmUrl = String.format(Locale.US,
                        "https://router.project-osrm.org/route/v1/driving/%f,%f;%f,%f?overview=full&geometries=geojson&steps=true",
                        currentPoint.getLongitude(), currentPoint.getLatitude(), destLon, destLat);

                JSONObject routeJson = new JSONObject(httpGet(osrmUrl));
                JSONObject route = routeJson.getJSONArray("routes").getJSONObject(0);

                double distanceMeters = route.getDouble("distance");
                double durationSeconds = route.getDouble("duration");

                // Ambil garis rute
                JSONArray coords = route.getJSONObject("geometry").getJSONArray("coordinates");
                List<GeoPoint> pathPoints = new ArrayList<>();
                for (int i = 0; i < coords.length(); i++) {
                    JSONArray c = coords.getJSONArray(i);
                    pathPoints.add(new GeoPoint(c.getDouble(1), c.getDouble(0)));
                }

                // Ambil langkah belokan (turn-by-turn)
                routeSteps.clear();
                JSONArray legs = route.getJSONArray("legs");
                JSONArray steps = legs.getJSONObject(0).getJSONArray("steps");
                for (int i = 0; i < steps.length(); i++) {
                    JSONObject step = steps.getJSONObject(i);
                    JSONObject maneuver = step.getJSONObject("maneuver");
                    JSONArray loc = maneuver.getJSONArray("location");
                    String type = maneuver.optString("type", "");
                    String modifier = maneuver.optString("modifier", "");
                    String street = step.optString("name", "");

                    RouteStep rs = new RouteStep();
                    rs.point = new GeoPoint(loc.getDouble(1), loc.getDouble(0));
                    rs.instruction = translateManeuver(type, modifier, street);
                    routeSteps.add(rs);
                }

                String distText = distanceMeters >= 1000
                        ? String.format(Locale.US, "%.1f km", distanceMeters / 1000.0)
                        : String.format(Locale.US, "%.0f m", distanceMeters);
                int mins = Math.max(1, (int) Math.round(durationSeconds / 60.0));
                String etaText = distText + " • " + mins + " mnt";
                String firstInstruction = routeSteps.isEmpty() ? "Ikuti rute" : routeSteps.get(0).instruction;

                runOnUiThread(() -> {
                    drawRouteOnMap(pathPoints);
                    tvEtaDistance.setText(etaText);
                    tvInstruction.setText(firstInstruction);
                    speak("Jarak " + distText + ", waktu tempuh " + mins + " menit. " + firstInstruction);
                });

            } catch (Exception e) {
                // Mode Offline Fallback jika sudah punya destPoint tersimpan
                runOnUiThread(() -> {
                    if (destPoint != null) {
                        double straightDist = currentPoint.distanceToAsDouble(destPoint);
                        tvEtaDistance.setText(String.format(Locale.US, "Offline: %.0f m", straightDist));
                        tvInstruction.setText("Mode Offline: Ikuti garis lurus");
                        speak("Koneksi terputus. Menampilkan arah garis lurus sejauh " + Math.round(straightDist) + " meter.");
                    } else {
                        tvInstruction.setText("Butuh internet untuk cari tujuan baru");
                        speak("Koneksi internet dibutuhkan untuk mencari lokasi baru.");
                    }
                });
            }
        }).start();
    }

    private String translateManeuver(String type, String modifier, String street) {
        String arah = "terus lurus";
        if (modifier.contains("left")) arah = "belok kiri";
        else if (modifier.contains("right")) arah = "belok kanan";
        else if (modifier.contains("uturn")) arah = "putar balik";
        else if (type.equals("arrive")) arah = "Anda telah tiba di tujuan";

        if (!street.isEmpty() && !type.equals("arrive")) {
            return arah + " ke " + street;
        }
        return arah;
    }

    private void drawRouteOnMap(List<GeoPoint> points) {
        if (routeLine != null) map.getOverlays().remove(routeLine);
        if (destMarker != null) map.getOverlays().remove(destMarker);

        routeLine = new Polyline();
        routeLine.setPoints(points);
        routeLine.setColor(Color.parseColor("#00E676"));
        routeLine.setWidth(10f);
        map.getOverlays().add(routeLine);

        destMarker = new Marker(map);
        destMarker.setPosition(destPoint);
        destMarker.setTitle("Tujuan");
        map.getOverlays().add(destMarker);

        map.getController().animateTo(currentPoint);
        map.invalidate();
    }

    private String httpGet(String urlStr) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestProperty("User-Agent", "NavWatch7-App/1.0");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) sb.append(line);
        reader.close();
        return sb.toString();
    }

    private void checkPermissions() {
        String[] perms = {
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.RECORD_AUDIO
        };
        ActivityCompat.requestPermissions(this, perms, 100);
        startLocationUpdates();
    }

    private void startLocationUpdates() {
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000, 3, this);
            locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000, 5, this);
        }
    }

    @Override
    public void onLocationChanged(@NonNull Location location) {
        currentPoint = new GeoPoint(location.getLatitude(), location.getLongitude());
        userMarker.setPosition(currentPoint);
        map.getController().animateTo(currentPoint);
        map.invalidate();

        // Update sisa jarak real-time
        if (destPoint != null) {
            double remMeters = currentPoint.distanceToAsDouble(destPoint);
            String distStr = remMeters >= 1000
                    ? String.format(Locale.US, "%.1f km", remMeters / 1000.0)
                    : String.format(Locale.US, "%.0f m", remMeters);
            int estMins = Math.max(1, (int) Math.round((remMeters / 1000.0) / 35.0 * 60.0));
            tvEtaDistance.setText(distStr + " • ~" + estMins + " mnt");

            // Cek apakah mendekati titik belok (< 35 meter)
            for (RouteStep step : routeSteps) {
                if (!step.spoken && currentPoint.distanceToAsDouble(step.point) < 35.0) {
                    step.spoken = true;
                    tvInstruction.setText(step.instruction);
                    speak(step.instruction);
                    break;
                }
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        if (speechRecognizer != null) speechRecognizer.destroy();
        super.onDestroy();
    }
}