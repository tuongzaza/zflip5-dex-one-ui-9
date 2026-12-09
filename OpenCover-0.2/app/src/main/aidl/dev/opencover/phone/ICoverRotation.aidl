package dev.opencover.phone;

import dev.opencover.desk.IDesk;

interface ICoverRotation {
    boolean rotate(int turns);
    IDesk desktop();
    boolean openCoverRecents();
}
