package dev.lsposed.fluidcloud;

/** Analytic critically damped motion. Retargeting never discards the current position or velocity. */
final class NotificationFolderSpring {
    private final double rate, limit;
    private double position, velocity, target;

    NotificationFolderSpring(double rate,double limit) {
        this.rate=rate;
        this.limit=limit;
    }
    float value() { return (float)position; }
    void reset(float value) { position=target=value; velocity=0; }
    void aim(float value) { target=value; }
    boolean moving() { return position!=target || velocity!=0; }

    boolean step(float seconds) {
        if (!moving()) return false;
        double dt=Math.min(.05,Math.max(0,seconds));
        double error=position-target, c=velocity+rate*error, decay=Math.exp(-rate*dt);
        double next=target+(error+c*dt)*decay;
        velocity=(velocity-rate*c*dt)*decay;
        if (Math.abs(next-position)>limit) {
            next=position+Math.copySign(limit,next-position);
            velocity=Math.copySign(Math.min(Math.abs(velocity),Math.abs(target-next)*rate),velocity);
        }
        position=next;
        if (Math.abs(position-target)<.0008 && Math.abs(velocity)<.016) {
            position=target;
            velocity=0;
        }
        return moving();
    }
}
