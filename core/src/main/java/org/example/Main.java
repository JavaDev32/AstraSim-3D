package org.example;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.g3d.Environment;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.IntAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.TextureAttribute;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.graphics.g3d.loader.G3dModelLoader;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.UBJsonReader;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;

public class Main extends ApplicationAdapter {
    private float posX = 0f, posY = 3.1f, posZ = 0f;
    private float speedX = 0f, speedY = 0f, speedZ = 0f;
    private float angleX = 0f, angleY = 0f, angleZ = 0f;

    private float dryMass = 3000f;
    private float fuelMass = 40000f;
    private float maxThrust = 750000f;
    private float fuelBurnRate = 100f;
    private float throttle = 1.0f;

    private float lastSentX = 0f, lastSentY = 0f, lastSentZ = 0f;
    private float lastSentAX = 0f, lastSentAY = 0f, lastSentAZ = 0f;
    private float networkTimer = 0f;
    private final ConcurrentHashMap<String, float[]> remoteStates = new ConcurrentHashMap<>();

    private PerspectiveCamera cam;
    private float camDistance = 35f;
    private float camYaw = 0f;
    private float camPitch = 20f;
    private int lastMouseX, lastMouseY;

    private Environment environment;
    private ModelBatch modelBatch;
    private Model rocketModel;
    private ModelInstance rocketInstance;
    private Texture fallbackTex;

    private Model padModel, towerModel, armModel;
    private ModelInstance padInstance, towerInstance, armInstance;

    private Model smokeModel;
    private ArrayList<ExhaustParticle> particles = new ArrayList<>();
    private float spawnTimer = 0f;
    private boolean isThrusting = false;
    private Vector3 tempNoseDir = new Vector3();

    static class ExhaustParticle {
        ModelInstance instance;
        float localX, localY, localZ;
        float vx, vy, vz, life, maxLife;
    }

    private Model earthModel, moonModel, skyModel;
    private ModelInstance earthInstance, moonInstance, skyInstance;
    private Texture earthTex, moonTex, skyTex;
    private final float EARTH_RADIUS = 63710f;
    private final float MOON_RADIUS = 17370f;
    private final float MOON_X = 120000f, MOON_Y = 30000f, MOON_Z = 0f;

    private Mesh starMesh;
    private ShaderProgram starShader;

    private volatile boolean isRunning = true;
    private Socket socket;
    private PrintWriter out;
    private final HashMap<String, ModelInstance> remoteRockets = new HashMap<>();

    @Override
    public void create() {
        modelBatch = new ModelBatch();

        Pixmap pixmap = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pixmap.setColor(Color.WHITE);
        pixmap.fill();
        fallbackTex = new Texture(pixmap);
        pixmap.dispose();

        extractGlbTextures();

        G3dModelLoader loader = new G3dModelLoader(new UBJsonReader());
        rocketModel = loader.loadModel(Gdx.files.internal("newnasarocket.g3db"), fileName -> {
            String cleanName = new File(fileName).getName();
            if (!cleanName.endsWith(".png")) cleanName += ".png";
            return Gdx.files.internal(cleanName).exists() ? new Texture(Gdx.files.internal(cleanName)) : fallbackTex;
        });
        rocketInstance = new ModelInstance(rocketModel);
        for (Material mat : rocketInstance.materials) {
            mat.set(IntAttribute.createCullFace(0));
        }

        ModelBuilder mb = new ModelBuilder();

        smokeModel = mb.createSphere(1f, 1f, 1f, 8, 8,
            new Material(ColorAttribute.createDiffuse(Color.YELLOW)),
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal);

        Material earthMat;
        if (Gdx.files.internal("earth.jpg").exists()) {
            earthTex = new Texture(Gdx.files.internal("earth.jpg"), true);
            earthTex.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
            earthMat = new Material(TextureAttribute.createDiffuse(earthTex));
        } else {
            earthMat = new Material(ColorAttribute.createDiffuse(new Color(0.1f, 0.45f, 0.85f, 1f)));
        }
        earthModel = mb.createSphere(EARTH_RADIUS * 2f, EARTH_RADIUS * 2f, EARTH_RADIUS * 2f, 64, 64, earthMat,
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal | VertexAttributes.Usage.TextureCoordinates);
        earthInstance = new ModelInstance(earthModel);
        earthInstance.transform.setToTranslation(0f, -EARTH_RADIUS, 0f).rotate(Vector3.X, -75f);

        Material moonMat;
        if (Gdx.files.internal("moon.jpg").exists()) {
            moonTex = new Texture(Gdx.files.internal("moon.jpg"), true);
            moonTex.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
            moonMat = new Material(TextureAttribute.createDiffuse(moonTex));
        } else {
            moonMat = new Material(ColorAttribute.createDiffuse(new Color(0.75f, 0.75f, 0.78f, 1f)));
        }
        moonModel = mb.createSphere(MOON_RADIUS * 2f, MOON_RADIUS * 2f, MOON_RADIUS * 2f, 48, 48, moonMat,
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal | VertexAttributes.Usage.TextureCoordinates);
        moonInstance = new ModelInstance(moonModel);
        moonInstance.transform.setToTranslation(MOON_X, MOON_Y, MOON_Z);

        if (Gdx.files.internal("milkyway.jpg").exists()) {
            skyTex = new Texture(Gdx.files.internal("milkyway.jpg"), true);
            skyTex.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
            Material skyMat = new Material(
                TextureAttribute.createDiffuse(skyTex),
                IntAttribute.createCullFace(0)
            );
            skyModel = mb.createSphere(250000f, 250000f, 250000f, 48, 48, skyMat,
                VertexAttributes.Usage.Position | VertexAttributes.Usage.TextureCoordinates);
            skyInstance = new ModelInstance(skyModel);
        }

        padModel = mb.createBox(26f, 3.0f, 26f,
            new Material(ColorAttribute.createDiffuse(Color.GRAY)),
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal);
        padInstance = new ModelInstance(padModel);
        padInstance.transform.setToTranslation(0f, 1.6f, 0f);

        towerModel = mb.createBox(3.5f, 24f, 3.5f,
            new Material(ColorAttribute.createDiffuse(new Color(0.8f, 0.15f, 0.15f, 1f))),
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal);
        towerInstance = new ModelInstance(towerModel);
        towerInstance.transform.setToTranslation(-7.5f, 15.1f, 0f);

        armModel = mb.createBox(6.5f, 0.8f, 1.2f,
            new Material(ColorAttribute.createDiffuse(Color.LIGHT_GRAY)),
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal);
        armInstance = new ModelInstance(armModel);
        armInstance.transform.setToTranslation(-4.5f, 19.1f, 0f);

        cam = new PerspectiveCamera(95, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        cam.near = 2f;
        cam.far = 300000f;
        cam.update();

        Gdx.input.setInputProcessor(new InputAdapter() {
            @Override
            public boolean scrolled(float amountX, float amountY) {
                camDistance = MathUtils.clamp(camDistance + amountY * (camDistance * 0.12f), 10f, 25000f);
                return true;
            }

            @Override
            public boolean touchDown(int screenX, int screenY, int pointer, int button) {
                lastMouseX = screenX;
                lastMouseY = screenY;
                return true;
            }

            @Override
            public boolean touchDragged(int screenX, int screenY, int pointer) {
                float deltaX = screenX - lastMouseX;
                float deltaY = screenY - lastMouseY;
                camYaw -= deltaX * 0.4f;
                camPitch = MathUtils.clamp(camPitch + deltaY * 0.4f, -85f, 85f);
                lastMouseX = screenX;
                lastMouseY = screenY;
                return true;
            }
        });

        environment = new Environment();
        environment.set(new ColorAttribute(ColorAttribute.AmbientLight, 0.6f, 0.6f, 0.6f, 1f));
        environment.add(new DirectionalLight().set(0.8f, 0.8f, 0.8f, -1f, -0.8f, -0.2f));

        setupStarfield();
        connectToServer();
    }

    private void extractGlbTextures() {
        try {
            File glb = new File("C:/Users/T/Downloads/Explorer Jupiter-C Rocket.glb");
            if (!glb.exists() || Gdx.files.local("JUPITE_1.png").exists()) return;

            byte[] data = Files.readAllBytes(glb.toPath());
            int count = 0;
            for (int i = 0; i < data.length - 8; i++) {
                if (data[i] == (byte) 0x89 && data[i + 1] == 0x50 && data[i + 2] == 0x4E && data[i + 3] == 0x47) {
                    for (int j = i + 8; j < data.length - 8; j++) {
                        if (data[j] == 0x49 && data[j + 1] == 0x45 && data[j + 2] == 0x4E && data[j + 3] == 0x44) {
                            int end = j + 8;
                            byte[] png = new byte[end - i];
                            System.arraycopy(data, i, png, 0, png.length);
                            count++;
                            Files.write(Paths.get("JUPITE_" + count + ".png"), png);
                            i = end;
                            break;
                        }
                    }
                }
            }
        } catch (Exception e) {
            Gdx.app.log("TEXTURE", "Extract skipped: " + e.getMessage());
        }
    }

    private void setupStarfield() {
        int starCount = 3000;
        float[] vertices = new float[starCount * 6];

        for (int i = 0; i < starCount; i++) {
            float theta = MathUtils.random(0f, MathUtils.PI2);
            float phi = (float) Math.acos(MathUtils.random(-1f, 1f));
            float radius = 200000f;

            float x = radius * MathUtils.sin(phi) * MathUtils.cos(theta);
            float y = radius * MathUtils.cos(phi);
            float z = radius * MathUtils.sin(phi) * MathUtils.sin(theta);

            float brightness = MathUtils.random(0.45f, 1.0f);
            float tint = MathUtils.random(0.85f, 1.0f);

            int idx = i * 6;
            vertices[idx] = x;
            vertices[idx + 1] = y;
            vertices[idx + 2] = z;
            vertices[idx + 3] = brightness * tint;
            vertices[idx + 4] = brightness;
            vertices[idx + 5] = brightness * (2f - tint);
        }

        starMesh = new Mesh(true, starCount, 0,
            new VertexAttribute(VertexAttributes.Usage.Position, 3, "a_position"),
            new VertexAttribute(VertexAttributes.Usage.ColorUnpacked, 3, "a_color"));
        starMesh.setVertices(vertices);

        String vert = "attribute vec3 a_position;\n" +
            "attribute vec3 a_color;\n" +
            "uniform mat4 u_projTrans;\n" +
            "varying vec3 v_color;\n" +
            "void main() {\n" +
            "    v_color = a_color;\n" +
            "    gl_Position = u_projTrans * vec4(a_position, 1.0);\n" +
            "    gl_PointSize = 2.0;\n" +
            "}";
        String frag = "#ifdef GL_ES\nprecision mediump float;\n#endif\n" +
            "varying vec3 v_color;\n" +
            "void main() {\n" +
            "    gl_FragColor = vec4(v_color, 1.0);\n" +
            "}";
        starShader = new ShaderProgram(vert, frag);
    }

    public void connectToServer() {
        new Thread(() -> {
            while (isRunning) {
                try {
                    socket = new Socket("localhost", 5000);
                    out = new PrintWriter(socket.getOutputStream(), true);
                    BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                    String line;
                    while (isRunning && (line = in.readLine()) != null) {
                        if (line.startsWith("REMOVE:")) {
                            remoteStates.remove(line.substring(7));
                        } else if (line.contains(":")) {
                            String[] parts = line.split(":");
                            String id = parts[0];
                            String[] v = parts[1].split(",");
                            if (v.length >= 6) {
                                remoteStates.put(id, new float[]{
                                    Float.parseFloat(v[0]), Float.parseFloat(v[1]), Float.parseFloat(v[2]),
                                    Float.parseFloat(v[3]), Float.parseFloat(v[4]), Float.parseFloat(v[5])
                                });
                            }
                        }
                    }

                    Gdx.app.log("CLIENT", "Connected to AstraSim-3D server!");


                    while (isRunning && (line = in.readLine()) != null) {
                        if (line.startsWith("REMOVE:")) {
                            remoteStates.remove(line.substring(7));
                        } else if (line.contains(":")) {
                            String[] parts = line.split(":");
                            String id = parts[0];
                            String[] v = parts[1].split(",");
                            if (v.length >= 6) {
                                remoteStates.put(id, new float[]{
                                    Float.parseFloat(v[0]), Float.parseFloat(v[1]), Float.parseFloat(v[2]),
                                    Float.parseFloat(v[3]), Float.parseFloat(v[4]), Float.parseFloat(v[5])
                                });
                            }
                        }
                    }
                } catch (Exception e) {
                    out = null;
                    remoteStates.clear();
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException ignored) {
                        break;
                    }
                }
            }
        }, "Multiplayer-Client-Thread").start();
    }

    @Override
    public void render() {
        float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.05f);
        handlerFlightControls(delta);

        Gdx.gl.glViewport(0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        Gdx.gl.glClearColor(0.01f, 0.01f, 0.02f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);

        modelBatch.begin(cam);
        if (skyInstance != null) {
            skyInstance.transform.setToTranslation(cam.position);
            modelBatch.render(skyInstance);
        }
        modelBatch.end();

        starShader.bind();
        starShader.setUniformMatrix("u_projTrans", cam.combined.cpy().translate(cam.position));
        starMesh.render(starShader, GL20.GL_POINTS);

        Gdx.gl.glClear(GL20.GL_DEPTH_BUFFER_BIT);

        modelBatch.begin(cam);
        modelBatch.render(earthInstance, environment);
        modelBatch.render(moonInstance, environment);
        modelBatch.render(padInstance, environment);
        modelBatch.render(towerInstance, environment);
        modelBatch.render(armInstance, environment);
        modelBatch.render(rocketInstance, environment);
        for (var entry : remoteStates.entrySet()) {
            float[] s = entry.getValue();

            // Get or create the 3D ModelInstance for this player ID
            ModelInstance remoteInst = remoteRockets.computeIfAbsent(entry.getKey(), k -> {
                ModelInstance inst = new ModelInstance(rocketModel);
                for (Material mat : inst.materials) mat.set(IntAttribute.createCullFace(0));
                return inst;
            });

            // State where the rocket lives (s[0..2]) and how it's rotated (s[3..5])
            remoteInst.transform.idt()
                .translate(s[0], s[1], s[2])   // Where the rocket lives (X, Y, Z)
                .rotate(Vector3.Y, s[4])       // Yaw rotation (angleY)
                .rotate(Vector3.X, s[3])       // Pitch rotation (angleX)
                .rotate(Vector3.Z, s[5])       // Roll rotation (angleZ)
                .scale(0.03f, 0.03f, 0.03f);   // Match your rocket's scale

            modelBatch.render(remoteInst, environment);
        }

        remoteRockets.keySet().removeIf(id -> !remoteStates.containsKey(id));
        for (var entry : remoteStates.entrySet()) {
            float[] s = entry.getValue();
            ModelInstance remoteInst = remoteRockets.computeIfAbsent(entry.getKey(), k -> {
                ModelInstance inst = new ModelInstance(rocketModel);
                for (Material mat : inst.materials) mat.set(IntAttribute.createCullFace(0));
                return inst;
            });
            remoteInst.transform.idt()
                .translate(s[0], s[1], s[2])
                .rotate(Vector3.Y, s[4])
                .rotate(Vector3.X, s[3])
                .rotate(Vector3.Z, s[5])
                .scale(0.03f, 0.03f, 0.03f);
            modelBatch.render(remoteInst, environment);
        }

        for (ExhaustParticle p : particles) {
            modelBatch.render(p.instance, environment);
        }
        modelBatch.end();
    }

    public void handlerFlightControls(float delta) {
        float turnSpeed = 100f;
        float gravityStrength = 9.8f;

        if (Gdx.input.isKeyPressed(Input.Keys.W)) angleX -= turnSpeed * delta;
        if (Gdx.input.isKeyPressed(Input.Keys.S)) angleX += turnSpeed * delta;
        if (Gdx.input.isKeyPressed(Input.Keys.A)) angleZ += turnSpeed * delta;
        if (Gdx.input.isKeyPressed(Input.Keys.D)) angleZ -= turnSpeed * delta;
        if (Gdx.input.isKeyPressed(Input.Keys.Q)) angleY -= turnSpeed * delta;
        if (Gdx.input.isKeyPressed(Input.Keys.E)) angleY += turnSpeed * delta;

        if (Gdx.input.isKeyJustPressed(Input.Keys.R)) {
            fuelMass = 40000f;
        }

        if (Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT)) {
            throttle = MathUtils.clamp(throttle + 0.5f * delta, 0.1f, 1.0f);
        }
        if (Gdx.input.isKeyPressed(Input.Keys.CONTROL_LEFT)) {
            throttle = MathUtils.clamp(throttle - 0.5f * delta, 0.1f, 1.0f);
        }

        float distX = 0f - posX;
        float distY = -EARTH_RADIUS - posY;
        float distZ = 0f - posZ;
        float distFromCenter = (float) Math.sqrt(distX * distX + distY * distY + distZ * distZ);

        speedX += (distX / distFromCenter) * gravityStrength * delta;
        speedY += (distY / distFromCenter) * gravityStrength * delta;
        speedZ += (distZ / distFromCenter) * gravityStrength * delta;

        float mDistX = MOON_X - posX;
        float mDistY = MOON_Y - posY;
        float mDistZ = MOON_Z - posZ;
        float distFromMoon = (float) Math.sqrt(mDistX * mDistX + mDistY * mDistY + mDistZ * mDistZ);

        float moonPull = 1.62f * ((MOON_RADIUS * MOON_RADIUS) / (distFromMoon * distFromMoon));
        speedX += (mDistX / distFromMoon) * moonPull * delta;
        speedY += (mDistY / distFromMoon) * moonPull * delta;
        speedZ += (mDistZ / distFromMoon) * moonPull * delta;

        float altitude = distFromCenter - EARTH_RADIUS;
        float karmanLine = 1000f;
        float airDensity = 0f;
        if (altitude < karmanLine) {
            float normalizedAlt = Math.max(0f, altitude) / karmanLine;
            airDensity = 1.225f * (float) Math.exp(-5.5f * normalizedAlt);
        }

        float currentSpeed = (float) Math.sqrt(speedX * speedX + speedY * speedY + speedZ * speedZ);
        if (airDensity > 0.0001f && currentSpeed > 2f) {
            float totalMass = dryMass + fuelMass;
            tempNoseDir.set(0f, 1f, 0f).rot(rocketInstance.transform).nor();
            float velDirX = speedX / currentSpeed;
            float velDirY = speedY / currentSpeed;
            float velDirZ = speedZ / currentSpeed;

            float alignment = Math.abs(tempNoseDir.x * velDirX + tempNoseDir.y * velDirY + tempNoseDir.z * velDirZ);
            float dragCoeff = MathUtils.lerp(1.4f, 0.25f, alignment);
            float dragForce = 0.5f * airDensity * (currentSpeed * currentSpeed) * dragCoeff;
            float dragDecel = Math.min((dragForce / totalMass) * delta, currentSpeed * 0.5f);

            speedX -= velDirX * dragDecel;
            speedY -= velDirY * dragDecel;
            speedZ -= velDirZ * dragDecel;
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.SPACE) && fuelMass > 0f) {
            isThrusting = !isThrusting;
        }
        if (fuelMass <= 0f) {
            isThrusting = false;
        }

        if (isThrusting) {
            fuelMass = Math.max(0f, fuelMass - fuelBurnRate * throttle * delta);
            float totalMass = dryMass + fuelMass;
            float acceleration = (maxThrust * throttle) / totalMass;

            tempNoseDir.set(0f, 1f, 0f).rot(rocketInstance.transform).nor();
            speedX += tempNoseDir.x * acceleration * delta;
            speedY += tempNoseDir.y * acceleration * delta;
            speedZ += tempNoseDir.z * acceleration * delta;

            spawnTimer += delta;
            while (spawnTimer >= 0.008f && particles.size() < 150) {
                spawnTimer -= 0.008f;
                ExhaustParticle p = new ExhaustParticle();
                p.instance = new ModelInstance(smokeModel);
                p.localX = 0f;
                p.localY = -0.8f;
                p.localZ = 0f;

                float exhaustSpeed = 25f + (20f * throttle);
                p.vx = MathUtils.random(-1.5f, 1.5f);
                p.vy = -exhaustSpeed;
                p.vz = MathUtils.random(-1.5f, 1.5f);
                p.maxLife = MathUtils.random(0.25f, 0.45f);
                p.life = p.maxLife;
                particles.add(p);
            }
        }

        posX += speedX * delta;
        posY += speedY * delta;
        posZ += speedZ * delta;

        if (Math.abs(posX) <= 13f && Math.abs(posZ) <= 13f && posY <= 3.1f && posY >= -2f) {
            posY = 3.1f;
            speedX = 0f;
            speedY = 0f;
            speedZ = 0f;
        } else {
            float newDist = Vector3.dst(posX, posY, posZ, 0f, -EARTH_RADIUS, 0f);
            if (newDist <= EARTH_RADIUS) {
                float pushScale = EARTH_RADIUS / newDist;
                posX = posX * pushScale;
                posY = -EARTH_RADIUS + (posY + EARTH_RADIUS) * pushScale;
                posZ = posZ * pushScale;
                speedX = 0f;
                speedY = 0f;
                speedZ = 0f;
            }
        }

        float newMoonDist = Vector3.dst(posX, posY, posZ, MOON_X, MOON_Y, MOON_Z);
        if (newMoonDist <= MOON_RADIUS) {
            float pushScale = MOON_RADIUS / newMoonDist;
            posX = MOON_X + (posX - MOON_X) * pushScale;
            posY = MOON_Y + (posY - MOON_Y) * pushScale;
            posZ = MOON_Z + (posZ - MOON_Z) * pushScale;
            speedX = 0f;
            speedY = 0f;
            speedZ = 0f;
        }

        rocketInstance.transform.idt()
            .translate(posX, posY, posZ)
            .rotate(Vector3.Y, angleY)
            .rotate(Vector3.X, angleX)
            .rotate(Vector3.Z, angleZ)
            .scale(0.03f, 0.03f, 0.03f);

        for (int i = particles.size() - 1; i >= 0; i--) {
            ExhaustParticle p = particles.get(i);
            p.life -= delta;
            if (p.life <= 0f) {
                particles.remove(i);
                continue;
            }
            p.localX += p.vx * delta;
            p.localY += p.vy * delta;
            p.localZ += p.vz * delta;

            float age = 1f - (p.life / p.maxLife);
            Color c = (age < 0.25f) ? Color.YELLOW : (age < 0.55f ? Color.ORANGE : Color.LIGHT_GRAY);
            ((ColorAttribute) p.instance.materials.first().get(ColorAttribute.Diffuse)).color.set(c);

            float size = (age < 0.7f) ? MathUtils.lerp(0.5f, 2.2f, age / 0.7f)
                : MathUtils.lerp(2.2f, 0.01f, (age - 0.7f) / 0.3f);

            p.instance.transform.idt()
                .translate(posX, posY, posZ)
                .rotate(Vector3.Y, angleY)
                .rotate(Vector3.X, angleX)
                .rotate(Vector3.Z, angleZ)
                .translate(p.localX, p.localY, p.localZ)
                .scale(size, size, size);
        }

        tempNoseDir.set(0f, 1f, 0f).rot(rocketInstance.transform).nor();
        float targetX = posX + tempNoseDir.x * 7f;
        float targetY = posY + tempNoseDir.y * 7f;
        float targetZ = posZ + tempNoseDir.z * 7f;

        float horizDist = camDistance * MathUtils.cosDeg(camPitch);
        float vertDist = camDistance * MathUtils.sinDeg(camPitch);
        float offsetX = horizDist * MathUtils.sinDeg(camYaw);
        float offsetZ = horizDist * MathUtils.cosDeg(camYaw);

        cam.position.set(targetX + offsetX, targetY + vertDist, targetZ + offsetZ);
        cam.up.set(0f, 1f, 0f);
        cam.lookAt(targetX, targetY, targetZ);
        cam.update();

        networkTimer += delta;
        if (out != null && networkTimer >= 0.05f &&
            (Math.abs(posX - lastSentX) > 0.01f || Math.abs(posY - lastSentY) > 0.01f || Math.abs(posZ - lastSentZ) > 0.01f ||
                Math.abs(angleX - lastSentAX) > 0.1f || Math.abs(angleY - lastSentAY) > 0.1f || Math.abs(angleZ - lastSentAZ) > 0.1f)) {
            out.println(posX + "," + posY + "," + posZ + "," + angleX + "," + angleY + "," + angleZ);
            lastSentX = posX;
            lastSentY = posY;
            lastSentZ = posZ;
            lastSentAX = angleX;
            lastSentAY = angleY;
            lastSentAZ = angleZ;
            networkTimer = 0f;
        }
    }

    @Override
    public void resize(int width, int height) {
        cam.viewportWidth = width;
        cam.viewportHeight = height;
        cam.update();
    }

    @Override
    public void dispose() {
        isRunning = false;
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {}
        modelBatch.dispose();
        smokeModel.dispose();
        earthModel.dispose();
        moonModel.dispose();
        padModel.dispose();
        towerModel.dispose();
        armModel.dispose();
        if (skyModel != null) skyModel.dispose();
        if (earthTex != null) earthTex.dispose();
        if (moonTex != null) moonTex.dispose();
        if (skyTex != null) skyTex.dispose();
        starMesh.dispose();
        starShader.dispose();
        rocketModel.dispose();
        fallbackTex.dispose();
    }
}
