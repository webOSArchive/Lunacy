/* Copyright 2009 Palm, Inc.  All rights reserved. */

SingleFlipViewModel = Foundations.Class.create
({
	initialize : function(url, centerCB, leftCB, rightCB)
	{
		this.url = url;
		this.centerCB = centerCB;
		this.leftCB = leftCB;
		this.rightCB = rightCB;
	},

	cleanup : function()
	{
	},

	// Mandatory callbacks for the ImageFlipView widget ==============
	jumpTo : function(new_index)
	{
		this.centerCB(this.url);
		this.leftCB(null);
		this.rightCB(null);
		return true;
	},

	goLeft : function()
	{
		return false;
	},

	goRight : function()
	{
		return false;
	}
});

