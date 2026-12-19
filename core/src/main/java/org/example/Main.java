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

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;

public class Main extends ApplicationAdapter {
    private float posX = 0f, posY = 3.1f, posZ = 0f;
    private float speedX = 0f, speedY = 0f, speedZ = 0f;
    private float angleX = 0f, angleY = 0f, angleZ = 0f;
    private Model moonModel, skyModel;
    private ModelInstance moonInstance, skyInstance;
    private Texture moonTex, skyTex;
    private final float MOON_RADIUS = 17370f;
    private final float MOON_X = 120000f, MOON_Y = 30000f, MOON_Z = 0f;

    private Model padModel, towerModel, armModel;
    private ModelInstance padInstance, towerInstance, armInstance;
    private float dryMass = 3000f;
    private float fuelMass = 40000f;
    private float maxThrust = 750000f;
    private float fuelBurnRate = 100f;
    private float throttle = 1.0f;

    private float lastSentX = 0f, lastSentY = 0f, lastSentZ = 0f;
    private float networkTimer = 0f;
    private Texture earthTex;
    private PerspectiveCamera cam;
    private float camDistance = 35f;
    private float camYaw = 0f;
    private float camPitch = 20f;
    private int lastMouseX, lastMouseY;

    private Environment environment;
    private ModelBatch modelBatch;
    private ModelInstance rocketInstance;
    private Texture fallbackTex;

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

    private Model earthModel;
    private ModelInstance earthInstance;
    private final float EARTH_RADIUS = 63710f;
    private Mesh starMesh;
    private ShaderProgram starShader;

    private Socket socket;
    private PrintWriter out;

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
        Model rocketModel = loader.loadModel(Gdx.files.internal("newnasarocket.g3db"), fileName -> {
            String cleanName = new File(fileName).getName();
            if (!cleanName.endsWith(".png")) cleanName += ".png";
            return Gdx.files.internal(cleanName).exists() ? new Texture(Gdx.files.internal(cleanName)) : fallbackTex;
        });
        rocketInstance = new ModelInstance(rocketModel);
        for (Material mat : rocketInstance.materials) {
            mat.set(com.badlogic.gdx.graphics.g3d.attributes.IntAttribute.createCullFace(0));
        }
        ModelBuilder mb = new ModelBuilder();

        smokeModel = mb.createSphere(1f, 1f, 1f, 8, 8,
            new Material(ColorAttribute.createDiffuse(Color.YELLOW)),
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal);
        // 1. Concrete launchpad platform sitting flush on Earth's surface at (0, 0, 0)
        padModel = mb.createBox(26f, 3.0f, 26f,
            new Material(ColorAttribute.createDiffuse(Color.GRAY)),
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal);
        padInstance = new ModelInstance(padModel);
        padInstance.transform.setToTranslation(0f, 1.6f, 0f); // Top surface sits at 1.6 + 1.5 = Y = 3.1f!
        // Top surface sits at 1.0 + 1.5 = Y = 2.5f!

// 2. Tall red steel gantry tower next to the rocket
        towerModel = mb.createBox(3.5f, 24f, 3.5f,
            new Material(ColorAttribute.createDiffuse(new Color(0.8f, 0.15f, 0.15f, 1f))),
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal);
        towerInstance = new ModelInstance(towerModel);
        towerInstance.transform.setToTranslation(-7.5f, 12f, 0f);

// 3. Horizontal umbilical swing-arm reaching from the tower toward the rocket's upper stage
        armModel = mb.createBox(6.5f, 0.8f, 1.2f,
            new Material(ColorAttribute.createDiffuse(Color.LIGHT_GRAY)),
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal);
        armInstance = new ModelInstance(armModel);
        armInstance.transform.setToTranslation(-4.5f, 16f, 0f);

        earthModel = mb.createSphere(EARTH_RADIUS * 2f, EARTH_RADIUS * 2f, EARTH_RADIUS * 2f, 64, 64,
            new Material(ColorAttribute.createDiffuse(new Color(0.1f, 0.45f, 0.85f, 1f))),
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal);
        earthInstance = new ModelInstance(earthModel);
        earthInstance.transform.setToTranslation(0f, -EARTH_RADIUS, 0f);
        earthTex = new Texture(Gdx.files.internal("earth.jpg"));
        earthTex.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);

        earthModel = mb.createSphere(EARTH_RADIUS * 2f, EARTH_RADIUS * 2f, EARTH_RADIUS * 2f, 64, 64,
            new Material(com.badlogic.gdx.graphics.g3d.attributes.TextureAttribute.createDiffuse(earthTex)),
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal | VertexAttributes.Usage.TextureCoordinates);
        earthInstance = new ModelInstance(earthModel);
        earthInstance.transform.setToTranslation(0f, -EARTH_RADIUS, 0f).rotate(Vector3.X, -55f);

        cam = new PerspectiveCamera(95, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        cam.near = 2f;
        cam.far = 200000f;
        // Moon sphere
        Material moonMat = Gdx.files.internal("moon.jpg").exists()
            ? new Material(TextureAttribute.createDiffuse(moonTex = new Texture(Gdx.files.internal("moon.jpg"))))
            : new Material(ColorAttribute.createDiffuse(Color.LIGHT_GRAY));
        moonModel = mb.createSphere(MOON_RADIUS * 2f, MOON_RADIUS * 2f, MOON_RADIUS * 2f, 48, 48, moonMat,
            VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal | VertexAttributes.Usage.TextureCoordinates);
        moonInstance = new ModelInstance(moonModel);
        moonInstance.transform.setToTranslation(MOON_X, MOON_Y, MOON_Z);

// 3D Rotating Milky Way Sky Sphere
        if (Gdx.files.internal("milkyway.jpg").exists()) {
            skyTex = new Texture(Gdx.files.internal("milkyway.jpg"));
            Material skyMat = new Material(TextureAttribute.createDiffuse(skyTex), IntAttribute.createCullFace(0));
            skyModel = mb.createSphere(250000f, 250000f, 250000f, 48, 48, skyMat,
                VertexAttributes.Usage.Position | VertexAttributes.Usage.TextureCoordinates);
            skyInstance = new ModelInstance(skyModel);
        }

        cam.update();

        Gdx.input.setInputProcessor(new InputAdapter() {
            @Override
            public boolean scrolled(float amountX, float amountY) {
                camDistance = MathUtils.clamp(camDistance + amountY * (camDistance * 0.12f), 10f, 15000f);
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
            float radius = 120000f;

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
            try {
                socket = new Socket("localhost", 5000);
                out = new PrintWriter(socket.getOutputStream(), true);
                Gdx.app.log("CLIENT", "Connected to server!");
            } catch (Exception e) {
                Gdx.app.log("CLIENT", "Could not connect to server: " + e.getMessage());
            }
        }).start();
    }

    @Override
    public void render() {
        float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.05f);
        handlerFlightControls(delta);

        Gdx.gl.glViewport(0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        Gdx.gl.glClearColor(0.01f, 0.01f, 0.02f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);

        starShader.bind();
        starShader.setUniformMatrix("u_projTrans", cam.combined.cpy().translate(cam.position));
        starMesh.render(starShader, GL20.GL_POINTS);

        modelBatch.begin(cam);
        modelBatch.render(padInstance, environment);
        modelBatch.render(towerInstance, environment);
        if (skyInstance != null) {
            skyInstance.transform.setToTranslation(cam.position);
            modelBatch.render(skyInstance);
        }
        modelBatch.render(moonInstance, environment);
        modelBatch.render(armInstance, environment);
        modelBatch.render(earthInstance, environment);
        modelBatch.render(rocketInstance, environment);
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
            float mDistX = MOON_X - posX, mDistY = MOON_Y - posY, mDistZ = MOON_Z - posZ;
            float distFromMoon = (float) Math.sqrt(mDistX * mDistX + mDistY * mDistY + mDistZ * mDistZ);
            float moonPull = 1.62f * ((MOON_RADIUS * MOON_RADIUS) / (distFromMoon * distFromMoon));
            speedX += (mDistX / distFromMoon) * moonPull * delta;
            speedY += (mDistY / distFromMoon) * moonPull * delta;
            speedZ += (mDistZ / distFromMoon) * moonPull * delta;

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
        // Moon surface collision (pushes rocket cleanly onto the lunar crust at MOON_RADIUS)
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

        posX += speedX * delta;
        posY += speedY * delta;
        posZ += speedZ * delta;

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
            (Math.abs(posX - lastSentX) > 0.01f || Math.abs(posY - lastSentY) > 0.01f || Math.abs(posZ - lastSentZ) > 0.01f)) {
            out.println(posX + "," + posY + "," + posZ);
            lastSentX = posX;
            lastSentY = posY;
            lastSentZ = posZ;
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
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {}
        modelBatch.dispose();
        smokeModel.dispose();
        earthModel.dispose();
        starMesh.dispose();
        starShader.dispose();
        rocketInstance.model.dispose();
        fallbackTex.dispose();
        padModel.dispose();
        towerModel.dispose();
        armModel.dispose();
    if(earthTex != null) {
        earthTex.dispose();
    }
    }
}
