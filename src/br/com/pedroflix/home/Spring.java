package br.com.pedroflix.home;

import android.view.Choreographer;

/**
 * Apple-style spring, parameterised like UIKit/SwiftUI: a damping ratio (1 = no overshoot) and a
 * response in seconds (how fast it reaches the target). It is not a duration: the settle time
 * emerges from the physics.
 *
 * Retargeting keeps the current value and velocity, so every motion can be interrupted and
 * redirected without a jump or a velocity "brick wall". Driven by the display's Choreographer,
 * idle when settled (no frame callbacks, no CPU), and snaps instantly when motion is reduced.
 */
final class Spring implements Choreographer.FrameCallback {
    interface Listener { void update(float value); }

    /** Default UI spring: critically damped, no bounce. */
    static final float CALM = 1f;
    /** Only for interactions that carry momentum (a lift, a release): a little overshoot. */
    static final float LIVELY = .78f;

    private final Listener listener;
    private final float precision;
    private float stiffness, damping;
    private float value, velocity, target;
    private long lastFrame;
    private boolean running;
    static boolean reduceMotion;

    Spring(float initial, float dampingRatio, float response, float precision, Listener listener) {
        this.value = initial; this.target = initial; this.precision = precision; this.listener = listener;
        configure(dampingRatio, response);
    }

    /** UIKit mapping: stiffness = (2π / response)², damping = 4π·ζ / response, mass = 1. */
    void configure(float dampingRatio, float response) {
        float omega = (float) (2 * Math.PI / Math.max(.05f, response));
        stiffness = omega * omega;
        damping = (float) (4 * Math.PI * dampingRatio / Math.max(.05f, response));
    }

    float value() { return value; }
    float target() { return target; }
    boolean running() { return running; }

    void animateTo(float destination) { animateTo(destination, velocity); }

    /** Starts from the on-screen value; an explicit velocity hands off a gesture's momentum. */
    void animateTo(float destination, float initialVelocity) {
        target = destination;
        if (reduceMotion) { snapTo(destination); return; }
        velocity = initialVelocity;
        if (!running) {
            running = true; lastFrame = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    void snapTo(float destination) {
        stop(); value = target = destination; velocity = 0; listener.update(value);
    }

    /** Adds velocity without changing the target: a nudge that settles back (refusal shake). */
    void kick(float impulse) {
        velocity += impulse;
        if (reduceMotion) return;
        if (!running) { running = true; lastFrame = 0; Choreographer.getInstance().postFrameCallback(this); }
    }

    void stop() {
        if (running) Choreographer.getInstance().removeFrameCallback(this);
        running = false;
    }

    @Override public void doFrame(long frameTimeNanos) {
        if (!running) return;
        float elapsed = lastFrame == 0 ? 1 / 60f : (frameTimeNanos - lastFrame) / 1_000_000_000f;
        lastFrame = frameTimeNanos;
        // A dropped frame must not make the integration explode: clamp, then fixed sub-steps.
        elapsed = Math.max(0, Math.min(elapsed, 1 / 20f));
        int steps = Math.max(1, (int) Math.ceil(elapsed / (1 / 240f)));
        float dt = elapsed / steps;
        for (int i = 0; i < steps; i++) {
            float force = -stiffness * (value - target) - damping * velocity;
            velocity += force * dt;            // semi-implicit Euler: stable for UI springs
            value += velocity * dt;
        }
        if (Math.abs(value - target) < precision && Math.abs(velocity) < precision * 12) {
            value = target; velocity = 0; running = false;
            listener.update(value);
            return;
        }
        listener.update(value);
        Choreographer.getInstance().postFrameCallback(this);
    }
}
