/* Copyright 2009 Palm, Inc.  All rights reserved. */

var AudioAssistantHelper = Foundations.Class.create({
	initialize: function(){
		
	},

	cleanup: function(){
		if (this.timerInterval)
			clearInterval(this.timerInterval);
	
		this._markDonePlaying();
	},
	
	deactivate: function() {
		if (this.audio) {
			if (!this.audio.paused) {
				this.audio.pause();
			}
			this._markDonePlaying();
		}
	},


	playRow : function(row, audioDiv, filePath){
		
		if (this.playingRow == row){
			this.audio.pause();
			this._markDonePlaying();
			
		} else {
			
		
			if (!this.audio){
				this.audio = AudioTag.extendElement(audioDiv);
				this.audio.palm.audioClass = Media.AudioClass.MEDIA;
				this.audio.addEventListener('ended', this._markDonePlaying.bind(this));
			}
		
			this._markDonePlaying();
		
			this.playingRow = row;
			this.playingRow.addClassName('active');
	
			this.playingPausePlayIconDiv = row.select('.music-preview-play')[0];
			this.playingPausePlayIconDiv.className = 'music-preview-stop';
	
			var oldSrc = this.audio.currentSrc;
			this.audio.src = filePath;
			// only call load if there was a song playing
			if (oldSrc) {
				this.audio.load();
			}
			this.audio.play();

			if (this.timerInterval)
				clearInterval (this.timerInterval);
	
			var progressBar = row.down('.progress-bar');
      var progressWidth = row.down('.progress-bar-background').getDimensions().width + 6;
			
			this.timerInterval = setInterval(function(){
				this._updateProgressBar (this.audio, progressBar, progressWidth);
			}.bind(this), 1000);
		}
	},

	_markDonePlaying : function(){
		if (this.playingRow){
			this.playingRow.removeClassName('active');
			this.playingPausePlayIconDiv.className = 'music-preview-play';
			
			var progressBar = this.playingRow.down('.progress-bar');
			progressBar.style.width = "0px";
			
			clearInterval(this.timerInterval);
		
			this.playingRow = null;
		}
	},

	_updateProgressBar : function(audio, progressBar, progressWidth){
		var duration = audio.duration;
		var currentTime = audio.currentTime;
		var percentage = 0;
	
		// wait until we have the duration
		if (duration){
			// the percentage of the progress bar to fill
      // percentage = (Math.ceil(currentTime) / Math.ceil(duration));
			percentage = (currentTime / duration);			
	
      // var progressBarWidth = Math.round(percentage*Math.pow(10,2))/Math.pow(10,2);
      // progressBar.style.width = "" + progressBarWidth + "px";
      progressBar.style.width = "" + (percentage * progressWidth) + "px";
		}
	},
	
});