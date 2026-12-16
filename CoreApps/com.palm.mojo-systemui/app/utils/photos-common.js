/* Copyright 2009 Palm, Inc.  All rights reserved. */


Photos = {};
Photos.Common = {};

Photos.Common.setupScroller = function(scene, listElement)
{
	scene.scroller = Mojo.View.getScrollerForElement(listElement);

	scene.addAsScrollListener = function(event)
	{
		Mojo.Log.info("Adding a new scroll listener");
		event.scroller.addListener(this);
		this.thumbLoader.pause();
	}.bind(scene);

	scene.moved = function(done, position)
	{
		if (done)
		{
			Mojo.Log.info("Done with scroll at:", position.y);
			this.thumbLoader.resume();
		}
	}.bind(scene);

	scene.scroller.addEventListener(Mojo.Event.scrollStarting,
					scene.addAsScrollListener, false);
};

Photos.Common.cleanupScroller = function(scene)
{
	scene.scroller.removeEventListener(Mojo.Event.scrollStarting,
						scene.addAsScrollListener);
};

