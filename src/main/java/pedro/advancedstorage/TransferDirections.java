package pedro.advancedstorage;

interface TransferDirections {
    String[] filters(boolean deny);
    boolean enabled(int direction,boolean receive);
    void setDirection(int direction,boolean receive,boolean allowed);

    static boolean allows(String[] whiteList,String[] blackList,String id) {
        return !ItemTransferSettings.matches(blackList,id)
            &&(!ItemTransferSettings.hasFilter(whiteList)||ItemTransferSettings.matches(whiteList,id));
    }
}
