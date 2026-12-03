package com.vjstb.ledscheme.devicendi;

/** Project-owned progressive packed-RGB contract, not a declaration of a native SDK structure. */
public record NdiFormat(int width,int height,int rateNumerator,int rateDenominator,PixelFormat pixels) {
    public enum PixelFormat { RGBX, BGRX }
    public NdiFormat {
        if(width<2||(width&1)!=0||height<1||rateNumerator<1||rateDenominator<1||pixels==null)
            throw new IllegalArgumentException("Positive dimensions, even width, positive rational rate and packed RGB format required");
        int a=rateNumerator,b=rateDenominator;while(b!=0){int remainder=a%b;a=b;b=remainder;}
        rateNumerator/=a;rateDenominator/=a;
        Math.multiplyExact(width,4); // Native stride and Java buffer length must be representable.
    }
    /** Includes every row's padding; a caller must apply its memory budget before native allocation. */
    public long bytes(int stride,long maxBytes) {
        if(stride<Math.multiplyExact(width,4)||(stride&3)!=0||maxBytes<1)
            throw new IllegalArgumentException("Invalid packed RGB stride or memory budget");
        long bytes=Math.multiplyExact((long)stride,height);
        if(bytes>maxBytes||bytes>Integer.MAX_VALUE)
            throw new IllegalArgumentException("Video buffer exceeds the memory budget");
        return bytes;
    }
}
