      *****************************************************************
      * EMPREC.cpy
      * Copybook: Employee Record Layout (201 bytes)
      *
      * Used as the KSDS VSAM input record in EMP-TAX-PROC.
      * ER-EMPLOYEE-ID (offset 0, length 9) is the VSAM primary key.
      *
      * Offset map:
      *    0- 8  ER-EMPLOYEE-ID       PIC X(9)
      *    9-33  ER-LAST-NAME         PIC X(25)
      *   34-53  ER-FIRST-NAME        PIC X(20)
      *   54-63  ER-DEPARTMENT        PIC X(10)
      *   64     ER-FILING-STATUS     PIC X
      *   65-75  ER-ANNUAL-SALARY     PIC 9(9)V99
      *   76-86  ER-FED-WITHHOLDING   PIC 9(9)V99
      *   87-91  ER-EFFECTIVE-RATE    PIC V9(5)
      *   92-93  ER-CALC-RETURN-CODE  PIC 9(2)
      *   94-101 ER-LAST-UPDATED      PIC X(8)
      *  102-103 ER-STATE-CODE        PIC X(2)
      *  104-114 ER-STATE-WITHHOLDING PIC 9(9)V99
      *  115-200 FILLER               PIC X(86)
      *
      * Usage:
      *   FD  EMPLOYEE-VSAM-FILE
      *       RECORD CONTAINS 201 CHARACTERS.
      *   COPY EMPREC.
      *****************************************************************
       01  EMPLOYEE-RECORD.
           05  ER-EMPLOYEE-ID       PIC X(9).
           05  ER-LAST-NAME         PIC X(25).
           05  ER-FIRST-NAME        PIC X(20).
           05  ER-DEPARTMENT        PIC X(10).
           05  ER-FILING-STATUS     PIC X.
           05  ER-ANNUAL-SALARY     PIC 9(9)V99.
           05  ER-FED-WITHHOLDING   PIC 9(9)V99.
           05  ER-EFFECTIVE-RATE    PIC V9(5).
           05  ER-CALC-RETURN-CODE  PIC 9(2).
           05  ER-LAST-UPDATED      PIC X(8).
           05  ER-STATE-CODE        PIC X(2).
           05  ER-STATE-WITHHOLDING PIC 9(9)V99.
           05  FILLER               PIC X(86).
