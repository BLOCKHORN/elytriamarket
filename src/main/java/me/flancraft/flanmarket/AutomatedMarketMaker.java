package me.flancraft.flanmarket;

public class AutomatedMarketMaker {

    public static class AMMResult {
        public final double coinsExchanged;
        public final double newCoinPool;
        public final double newSharePool;
        public final double executionPrice;
        public final double priceImpact;

        public AMMResult(double coinsExchanged, double newCoinPool, double newSharePool, double executionPrice, double priceImpact) {
            this.coinsExchanged = coinsExchanged;
            this.newCoinPool = newCoinPool;
            this.newSharePool = newSharePool;
            this.executionPrice = executionPrice;
            this.priceImpact = priceImpact;
        }
    }

    public static AMMResult calculateBuy(double coinPool, double sharePool, int sharesToBuy) {
        if (sharesToBuy >= sharePool) return null;

        double k = coinPool * sharePool;
        double newSharePool = sharePool - sharesToBuy;
        double newCoinPool = k / newSharePool;
        
        double coinsRequired = newCoinPool - coinPool;
        double executionPrice = coinsRequired / sharesToBuy;
        
        double oldPrice = coinPool / sharePool;
        double newPrice = newCoinPool / newSharePool;
        double priceImpact = (newPrice - oldPrice) / oldPrice;

        return new AMMResult(coinsRequired, newCoinPool, newSharePool, executionPrice, priceImpact);
    }

    public static AMMResult calculateSell(double coinPool, double sharePool, int sharesToSell) {
        double k = coinPool * sharePool;
        double newSharePool = sharePool + sharesToSell;
        double newCoinPool = k / newSharePool;
        
        double coinsReturned = coinPool - newCoinPool;
        double executionPrice = coinsReturned / sharesToSell;

        double oldPrice = coinPool / sharePool;
        double newPrice = newCoinPool / newSharePool;
        double priceImpact = (newPrice - oldPrice) / oldPrice;

        return new AMMResult(coinsReturned, newCoinPool, newSharePool, executionPrice, priceImpact);
    }
}