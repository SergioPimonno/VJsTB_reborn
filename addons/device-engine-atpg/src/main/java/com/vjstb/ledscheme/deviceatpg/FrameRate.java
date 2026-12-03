package com.vjstb.ledscheme.deviceatpg;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/** Exact nominal rate. This value never represents measured presentation or device FPS. */
public record FrameRate(int numerator, int denominator) {
    private static final BigInteger BILLION=BigInteger.valueOf(1_000_000_000L);
    public FrameRate {
        if(numerator<=0||denominator<=0)throw new IllegalArgumentException("Frame rate must be positive");
        int gcd=BigInteger.valueOf(numerator).gcd(BigInteger.valueOf(denominator)).intValueExact();numerator/=gcd;denominator/=gcd;
    }
    /** Decimal rates stay exact; 59.94 is 2997/50, not an alias for 60000/1001. */
    public static FrameRate parse(String text){
        Objects.requireNonNull(text);String value=text.strip();
        if(value.length()>64)throw new IllegalArgumentException("Frame rate text is too long");
        try{
            BigInteger n,d;
            if(value.matches("[0-9]+/[0-9]+")){String[] parts=value.split("/");n=new BigInteger(parts[0]);d=new BigInteger(parts[1]);}
            else if(value.matches("[0-9]+([.,][0-9]+)?")){BigDecimal decimal=new BigDecimal(value.replace(',','.'));n=decimal.unscaledValue();d=BigInteger.TEN.pow(decimal.scale());}
            else throw new IllegalArgumentException("Use a positive decimal or numerator/denominator");
            if(n.signum()<=0||d.signum()<=0)throw new IllegalArgumentException("Frame rate must be positive");
            BigInteger gcd=n.gcd(d);return new FrameRate(n.divide(gcd).intValueExact(),d.divide(gcd).intValueExact());
        }catch(ArithmeticException|NumberFormatException failure){throw new IllegalArgumentException("Frame rate exceeds integer rational range",failure);}
    }
    public String expression(){return numerator+"/"+denominator;}
    /** First integral nanosecond at which this frame is due; compute from the index, never repeated rounded steps. */
    public BigInteger deadlineNanos(long frameIndex){
        if(frameIndex<0)throw new IllegalArgumentException("Negative frame index");
        BigInteger scaled=BigInteger.valueOf(frameIndex).multiply(BILLION).multiply(BigInteger.valueOf(denominator));
        return scaled.add(BigInteger.valueOf(numerator-1L)).divide(BigInteger.valueOf(numerator));
    }
    /** Index of the latest due frame at an elapsed monotonic time; no wall-clock timestamp is accepted. */
    public BigInteger frameIndexAtNanos(long elapsedNanos){
        if(elapsedNanos<0)throw new IllegalArgumentException("Negative elapsed time");
        return BigInteger.valueOf(elapsedNanos).multiply(BigInteger.valueOf(numerator)).divide(BILLION.multiply(BigInteger.valueOf(denominator)));
    }
}
