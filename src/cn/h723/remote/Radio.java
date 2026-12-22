package cn.h723.remote;

import java.io.IOException;

/** open() returns only after the return path is available. One session per connection. */
interface Radio {
    interface Receiver {
        void receive(byte[] bytes,int length);
        void failed(String reason);
    }
    void open(Receiver sink)throws IOException,InterruptedException;
    void write(byte[] frame)throws IOException,InterruptedException;
    boolean ble();
    void close();
}
