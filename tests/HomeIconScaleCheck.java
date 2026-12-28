package io.github.hyperpriv;

public final class HomeIconScaleCheck {
    private static final String SAMPLE = "Result: Bundle[{iconDefaultScale=0.6496063, iconMinScale=0.52, "
            + "iconCurrentScale=0.69, cellWidth=254, iconMaxScale=0.69}]";
    private static void require(boolean condition) {
        if (!condition) throw new AssertionError("Native home scale");
    }
    public static void main(String[] args) {
        HomeIconScale scale=HomeIconScale.parse(SAMPLE);
        require(scale != null && scale.percent(scale.min)==80 && scale.percent(scale.current)==106);
        require(scale.verifiedFoldGrid() && scale.foldTarget()==.77952754f);
        require(!HomeIconScale.parse(SAMPLE.replace("254","240")).verifiedFoldGrid());
        require(!HomeIconScale.parse(SAMPLE.replace("iconMaxScale=0.69","iconMaxScale=0.75")).verifiedFoldGrid());
        HomeIconScale inner=HomeIconScale.parse(SAMPLE.replace("254","224").replace("0.6496063","0.65")
                .replace("0.52","0.54").replace("0.69","0.78"));
        require(inner.verifiedFoldGrid() && inner.percent(inner.current)==120 && inner.foldTarget()==inner.max);
        require(scale.value(80)==.52f && scale.value(100)==scale.base && scale.value(106)==.69f);
        require(scale.value(150)==.69f && scale.value(1)==.52f);
        require(!scale.sameGrid(HomeIconScale.parse(SAMPLE.replace("254","311"))));
        for(String invalid : new String[]{null,"Result: null",SAMPLE.replace("0.52","NaN"),
                SAMPLE.replace("cellWidth","other"),SAMPLE.replace("0.52","0.71"),
                SAMPLE.replace("0.6496063","0.7"),SAMPLE.replace("254","254, cellWidth=320")})
            require(HomeIconScale.parse(invalid)==null);
        System.out.println("OS4 native icon scale bounds, exact defaults, changed grid and malformed results passed");
    }
}
