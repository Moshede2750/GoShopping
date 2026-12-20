package com.goshopping;

import java.util.function.BooleanSupplier;

record Admin(String actor, BooleanSupplier allowed) {}
