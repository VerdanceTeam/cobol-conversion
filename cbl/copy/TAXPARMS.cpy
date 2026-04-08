      *****************************************************************
      * TAXPARMS.cpy
      * Copybook: Federal Tax Calculation Parameter Block
      *
      * Shared between EMP-TAX-PROC (WORKING-STORAGE) and
      * FED-TAX-CALC (LINKAGE SECTION).
      *
      * Usage:
      *   COPY TAXPARMS.
      *****************************************************************
       01  TAX-PARMS.
           05  TP-ANNUAL-SALARY     PIC 9(9)V99.
           05  TP-FILING-STATUS     PIC X.
               88  TP-SINGLE                    VALUE 'S'.
               88  TP-MARRIED-JOINT             VALUE 'M'.
               88  TP-MARRIED-SEPARATE          VALUE 'P'.
               88  TP-HEAD-OF-HOUSEHOLD         VALUE 'H'.
           05  TP-WITHHOLDING       PIC 9(9)V99.
           05  TP-EFFECTIVE-RATE    PIC V9(5).
           05  TP-RETURN-CODE       PIC 9(2).
               88  TP-SUCCESS                   VALUE 0.
               88  TP-INVALID-SALARY            VALUE 1.
               88  TP-INVALID-STATUS            VALUE 2.
