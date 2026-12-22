package cn.h723.remote;

/** Single-owner momentary steering. No transfer or reactivation on a slide. */
final class TurnKeys {
    static final int LEFT=-1, RIGHT=1;
    private int owner=-1;
    private int direction;

    boolean down(int id,int side){
        if(owner!=-1 || id<0 || (side!=LEFT && side!=RIGHT))return false;
        owner=id;
        direction=side;
        return true;
    }
    int value(){return direction*100;}
    boolean held(){return owner!=-1;}
    boolean ends(int id,boolean inside,boolean lifted){
        return held() && (owner!=id || !inside || lifted);
    }
    int owner(){return owner;}
    void reset(){owner=-1;direction=0;}
}
