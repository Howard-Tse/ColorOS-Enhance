package dev.howard.colorosenhance.icons;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class BluetoothStateReaderTest {
    @Test public void onlyCurrentConnectionsQualifyAndZeroBatteryIsValid() {
        Policy p=new Policy();p.bluetoothConnected=true;
        p.bluetoothController.devices=List.of(new Cached(false,90,0));
        assertEquals(Boolean.FALSE,BluetoothStateReader.read(p).qualified());
        p.bluetoothController.devices=List.of(new Cached(true,0,0));
        assertEquals(Boolean.TRUE,BluetoothStateReader.read(p).qualified());
        p.bluetoothConnected=false;
        assertFalse(BluetoothStateReader.read(p).connected());
    }
    @Test public void headphonesWithoutBatteryQualifyButOrdinaryUnknownBatteryDevicesDoNot() {
        Policy p=new Policy();p.bluetoothConnected=true;
        p.bluetoothController.devices=List.of(new Cached(true,-1,0x418));
        assertEquals(Boolean.TRUE,BluetoothStateReader.read(p).qualified());
        p.bluetoothController.devices=List.of(new Cached(true,-1,0x580));
        assertEquals(Boolean.FALSE,BluetoothStateReader.read(p).qualified());
    }
    @Test public void splitEarbudBatteryAndLeAudioAreSupported() {
        Policy p=new Policy();p.bluetoothConnected=true;
        p.bluetoothController.devices=List.of(new SplitBattery());
        assertEquals(Boolean.TRUE,BluetoothStateReader.read(p).qualified());
        p.bluetoothController.devices=List.of(new LeAudio());
        assertEquals(Boolean.TRUE,BluetoothStateReader.read(p).qualified());
    }
    @Test public void missingContractPreservesUnknownInsteadOfHidingConnections() {
        assertFalse(BluetoothStateReader.read(new Object()).known());
        Policy p=new Policy();p.bluetoothConnected=true;p.bluetoothController.devices=List.of(new Object());
        assertTrue(BluetoothStateReader.read(p).known());assertNull(BluetoothStateReader.read(p).qualified());
    }
    static class Modern extends Policy {
        int bluetoothBatteryLevel=-1;
        boolean bluetoothDownloading,bluetoothUploading;
        Modern(){bluetoothConnected=true;}
    }
    static class Active extends Cached {
        Active(int battery, int classification){super(true,battery,classification);}
        public boolean isActiveDevice(int profile){return profile==1;}
    }
    private static BluetoothStateReader.Display display(Policy p){return BluetoothStateReader.snapshot(p).display();}
    @Test public void separatesDeviceClassVisibilityAndNativeBatterySlot() {
        Modern p = new Modern();
        p.bluetoothController.devices=List.of(new Cached(true,72,0x580));
        assertEquals("connected",display(p).state());
        p.bluetoothBatteryLevel=8;
        assertEquals(BluetoothStateReader.Display.connected(false,72),display(p));
        p.bluetoothController.devices=List.of(new Cached(true,72,0x418));
        assertEquals("headphones_power",display(p).state());
        p.bluetoothBatteryLevel=-1;
        assertEquals("headphones",display(p).state());
        assertTrue(BluetoothStateReader.read(p).qualified());
        p.bluetoothConnected=false;
        assertEquals("idle",display(p).state());
    }
    @Test public void respectsActiveAudioProfileAndNeverBorrowsBatteryFromAnotherDevice() {
        Modern p = new Modern();
        p.bluetoothBatteryLevel=6;
        var keyboard=new Cached(true,57,0x540);
        var headset=new Active(12,0x404);
        p.bluetoothController.devices=List.of(keyboard,headset);
        assertEquals(BluetoothStateReader.Display.connected(true,-1),display(p));
        p.bluetoothBatteryLevel=2;
        p.bluetoothController.devices=List.of(headset,keyboard);
        assertEquals(BluetoothStateReader.Display.connected(true,12),display(p));
        p.bluetoothUploading=true;
        assertEquals("transfer",display(p).state());
        p.bluetoothUploading=false;
        p.bluetoothDownloading=true;
        assertEquals("transfer",display(p).state());
        p.bluetoothDownloading=false;
        p.bluetoothController.devices=List.of(new Cached(true,15,0x420));
        assertEquals(BluetoothStateReader.Display.connected(false,15),display(p));
        p.bluetoothController.devices=List.of(new Cached(true,15,0x414));
        assertEquals("device_power",display(p).state());
    }
    @Test public void emptyGaugeIsNotMissingAndSplitLevelsDoNotUseTheChargingCase() {
        Modern p=new Modern();
        p.bluetoothController.devices=List.of(new Cached(true,0,0x418));
        p.bluetoothBatteryLevel=0;
        assertEquals(BluetoothStateReader.Display.connected(true,0),display(p));
        p.bluetoothController.devices=List.of(new SplitBattery());
        p.bluetoothBatteryLevel=5;
        assertEquals(BluetoothStateReader.Display.connected(true,42),display(p));
        p.bluetoothController.devices=List.of(new LeAudio());
        p.bluetoothBatteryLevel=-1;
        assertEquals("connected",display(p).state());
        assertTrue(BluetoothStateReader.read(p).qualified());
        p.bluetoothBatteryLevel=10;
        assertEquals(-1,display(p).percent());
        assertNull(BluetoothStateReader.snapshot(new Object()).display());
    }
    @Test public void oemSlotsMatchColorOsIncludingTopAndBottomClamps() {
        int[] pct={-1,0,1,2,10,11,20,21,80,81,89,90,91,100,101};
        int[] expected={-1,0,0,1,1,2,2,3,8,9,9,9,9,9,-1};
        for(int i=0;i<pct.length;i++)assertEquals(expected[i],BluetoothStateReader.bucket(pct[i]));
    }
    static class Policy {boolean bluetoothConnected;Controller bluetoothController=new Controller();}
    static class Controller {List<?> devices=List.of();public List<?> getConnectedDevices(){return devices;}}
    static class Cached {
        boolean connected;int battery,classification;
        Cached(boolean connected,int battery,int classification){this.connected=connected;this.battery=battery;this.classification=classification;}
        public boolean isConnected(){return connected;}
        public int getBatteryLevel(){return battery;}
        public Device getDevice(){return new Device(classification);}
    }
    static class Device {int c;Device(int c){this.c=c;}public Classification getBluetoothClass(){return new Classification(c);}}
    static class Classification {int c;Classification(int c){this.c=c;}public int getDeviceClass(){return c;}}
    static class SplitBattery extends Cached {
        SplitBattery(){super(true,-1,0);}
        public Levels getBatteryLevelsInfo(){return new Levels();}
    }
    static class Levels {
        public int getLeftBatteryLevel(){return 42;}
        public int getRightBatteryLevel(){return -1;}
        public int getCaseBatteryLevel(){return -1;}
        public int getOverallBatteryLevel(){return -1;}
    }
    static class LeAudio extends Cached {LeAudio(){super(true,-1,0);}public boolean isConnectedLeAudioDevice(){return true;}}
}
