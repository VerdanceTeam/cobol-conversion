//*
//* EMP-TAX-PROC.jcl
//* Run the Employee Federal and State Tax Withholding Processor.
//*
//* Pre-requisites:
//*   - EMPVSAM  : KSDS VSAM cluster must already be defined and loaded
//*   - STATETAX : Sequential dataset with state tax rates (7-byte
//*                fixed-length records: PIC X(2) + PIC V9(5))
//*   - EMPTAXO  : Output PS dataset will be created (or replaced)
//*   - STEPLIB  : Load library containing EMP-TAX-PROC and FED-TAX-CALC
//*
//* Return codes:
//*   0  - Normal completion
//*   8  - File open or I/O error (see SYSOUT for details)
//*
//EMPTAX   JOB (ACCT),'EMP TAX PROC',
//             CLASS=A,
//             MSGCLASS=X,
//             MSGLEVEL=(1,1),
//             NOTIFY=&SYSUID
//*
//*-------------------------------------------------------------------
//* STEP 1: Run the COBOL tax withholding calculation
//*-------------------------------------------------------------------
//CALCTAX  EXEC PGM=EMP-TAX-PROC,REGION=4M
//*
//* Load library containing EMP-TAX-PROC and FED-TAX-CALC
//STEPLIB  DD  DSN=YOUR.LOAD.LIBRARY,DISP=SHR
//*
//* KSDS VSAM input cluster (must be pre-defined and loaded)
//EMPVSAM  DD  DSN=YOUR.EMPLOYEE.VSAM.CLUSTER,
//             DISP=SHR
//*
//* State tax rate reference file (sequential, LRECL=7)
//STATETAX DD  DSN=YOUR.STATE.TAX.RATES,
//             DISP=SHR
//*
//* Sequential output file - employee records updated with withholding
//EMPTAXO  DD  DSN=YOUR.EMPLOYEE.TAX.OUTPUT,
//             DISP=(NEW,CATLG,DELETE),
//             UNIT=SYSDA,
//             SPACE=(CYL,(5,2)),
//             DCB=(RECFM=FB,LRECL=201,BLKSIZE=0)
//*
//* Control report / messages
//SYSOUT   DD  SYSOUT=*
//*
//* JES job log
//JESLOG   DD  SYSOUT=*
//*
//
//*-------------------------------------------------------------------
//* Optional STEP 2: Define the VSAM cluster (run once to set up)
//* Comment out after initial creation.
//*-------------------------------------------------------------------
//* DEFVSAM  EXEC PGM=IDCAMS
//* SYSPRINT DD  SYSOUT=*
//* SYSIN    DD  *
//*   DEFINE CLUSTER                            -
//*     (NAME(YOUR.EMPLOYEE.VSAM.CLUSTER)       -
//*      INDEXED                                -
//*      KEYS(9 0)                              -
//*      RECORDSIZE(201 201)                    -
//*      CYLINDERS(10 5)                        -
//*      FREESPACE(20 10)                       -
//*      SHAREOPTIONS(2 3))                     -
//*     DATA                                    -
//*       (NAME(YOUR.EMPLOYEE.VSAM.CLUSTER.DATA) -
//*        CONTROLINTERVALSIZE(4096))           -
//*     INDEX                                   -
//*       (NAME(YOUR.EMPLOYEE.VSAM.CLUSTER.INDEX))
//* /*
//*
//*-------------------------------------------------------------------
//* Optional STEP 3: Load sample employee data via REPRO (run once)
//* Requires a flat-file seed dataset with records in the VSAM layout.
//*-------------------------------------------------------------------
//* LOADVSAM EXEC PGM=IDCAMS
//* SYSPRINT DD  SYSOUT=*
//* SYSIN    DD  *
//*   REPRO INFILE(EMPSEED)                     -
//*         OUTFILE(EMPVSAM)
//* /*
//* EMPVSAM  DD  DSN=YOUR.EMPLOYEE.VSAM.CLUSTER,DISP=SHR
//* EMPSEED  DD  DSN=YOUR.EMPLOYEE.SEED.FILE,DISP=SHR
//*
